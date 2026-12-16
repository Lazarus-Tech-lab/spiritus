"""Spiritus API client: REST over requests.Session + SSE event stream.

Runs network on background threads and emits Qt signals on the main thread.
Auth: Bearer access_token; on 401, auto-refresh via POST /api/auth/refresh
using cookies kept in the session (refreshToken lives in httpOnly cookie).
"""

from __future__ import annotations

import json
import threading
from typing import Callable, Dict, List, Optional

import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

from PyQt6.QtCore import QObject, QThread, pyqtSignal
from PyQt6.QtNetwork import QNetworkAccessManager  # unused-ish, keep import light

from models import Auth, Chat, Message


class ApiResult:
    __slots__ = ("ok", "status", "data", "error", "raw")

    def __init__(self, ok: bool, status: int = 0, data=None, error: str = "", raw: bytes = b""):
        self.ok = ok
        self.status = status
        self.data = data
        self.error = error
        self.raw = raw


class _RestThread(QThread):
    """One-off REST request on a background thread."""
    done = pyqtSignal(object)  # ApiResult

    def __init__(self, fn: Callable[[], ApiResult]):
        super().__init__()
        self._fn = fn

    def run(self) -> None:
        try:
            res = self._fn()
        except Exception as e:  # noqa: BLE001
            res = ApiResult(False, 0, error=str(e))
        self.done.emit(res)


class _SseThread(QThread):
    """Persistent SSE stream to /api/events/stream."""
    event = pyqtSignal(dict)
    error = pyqtSignal(str)
    opened = pyqtSignal()
    closed = pyqtSignal()

    def __init__(self, url: str, headers: Dict[str, str]):
        super().__init__()
        self._url = url
        self._headers = headers
        self._stop = threading.Event()
        self._resp: Optional[requests.Response] = None

    def run(self) -> None:
        try:
            self._resp = requests.get(
                self._url,
                headers=self._headers,
                stream=True,
                timeout=(10, 300),
            )
            self._resp.raise_for_status()
            self.opened.emit()
            buf = ""
            for chunk in self._resp.iter_content(chunk_size=256, decode_unicode=True):
                if self._stop.is_set():
                    break
                if not chunk:
                    continue
                buf += chunk
                while "\n\n" in buf:
                    block, buf = buf.split("\n\n", 1)
                    data = self._parse_sse_block(block)
                    if data is not None:
                        self.event.emit(data)
        except Exception as e:  # noqa: BLE001
            self.error.emit(str(e))
        finally:
            self.closed.emit()

    def stop(self) -> None:
        self._stop.set()
        try:
            if self._resp and self._resp.raw:
                self._resp.raw.close()
        except Exception:
            pass

    @staticmethod
    def _parse_sse_block(block: str) -> Optional[dict]:
        data = None
        for line in block.splitlines():
            line = line.strip()
            if line.startswith("data:"):
                data = line[len("data:"):].strip()
        if data is None:
            return None
        try:
            return json.loads(data)
        except json.JSONDecodeError:
            return None


class ApiClient(QObject):
    # Session
    loggedIn = pyqtSignal(object, str)  # Auth, error
    authExpired = pyqtSignal()
    error = pyqtSignal(str)

    # Chats
    chatsLoaded = pyqtSignal(object, str)  # List[Chat], error
    chatLoaded = pyqtSignal(object, str)   # Chat, error

    # Messages
    messagesLoaded = pyqtSignal(object, object, str)  # List[Message], nextCursor, error
    messageSent = pyqtSignal(object, str)             # Message, error
    messageDeleted = pyqtSignal(str, str)             # messageId, error

    # SSE
    sseEvent = pyqtSignal(dict)
    sseOpened = pyqtSignal()
    sseError = pyqtSignal(str)

    def __init__(self, base_url: str = "http://localhost:8080", notification_url: str = "http://localhost:8081"):
        super().__init__()
        self.base_url = base_url.rstrip("/")
        self.notification_url = notification_url.rstrip("/")
        self._sess = requests.Session()
        self._sess.headers.update({"Accept": "application/json"})
        adapter = HTTPAdapter(max_retries=Retry(total=2, backoff_factor=0.3))
        self._sess.mount("http://", adapter)
        self._sess.mount("https://", adapter)
        self._auth: Optional[Auth] = None
        self._sse: Optional[_SseThread] = None
        self._lock = threading.Lock()

    # ---- session helpers -------------------------------------------------
    def set_token(self, token: str) -> None:
        self._sess.headers["Authorization"] = f"Bearer {token}"

    def set_base_urls(self, api_url: str, notif_url: str) -> None:
        self.base_url = api_url.rstrip("/")
        self.notification_url = notif_url.rstrip("/")

    def clear_token(self) -> None:
        self._sess.headers.pop("Authorization", None)

    def _auth_header(self) -> Dict[str, str]:
        return {"Authorization": self._sess.headers.get("Authorization", "")}

    # ---- auth ------------------------------------------------------------
    def login(self, username: str, password: str) -> None:
        def go() -> ApiResult:
            r = self._sess.post(
                f"{self.base_url}/api/auth/login",
                json={"username": username, "password": password},
                timeout=20,
            )
            if r.ok:
                o = r.json()
                self._auth = Auth.from_json(o)
                self.set_token(o.get("accessToken", ""))
                return ApiResult(True, r.status_code, data=self._auth)
            return ApiResult(False, r.status_code, error=r.text)

        t = _RestThread(go)
        t.done.connect(self._on_login_done)
        t.start()

    def _on_login_done(self, res: ApiResult) -> None:
        if res.ok:
            self.loggedIn.emit(res.data, "")
        else:
            self.loggedIn.emit(None, res.error or f"HTTP {res.status}")

    def register(self, username: str, display_name: str, password: str) -> None:
        def go() -> ApiResult:
            r = self._sess.post(
                f"{self.base_url}/api/auth/register",
                json={"username": username, "displayName": display_name, "password": password},
                timeout=20,
            )
            if r.ok:
                o = r.json()
                self._auth = Auth.from_json(o)
                self.set_token(o.get("accessToken", ""))
                return ApiResult(True, r.status_code, data=self._auth)
            return ApiResult(False, r.status_code, error=r.text)

        t = _RestThread(go)
        t.done.connect(self._on_login_done)
        t.start()

    def refresh(self) -> None:
        def go() -> ApiResult:
            r = self._sess.post(f"{self.base_url}/api/auth/refresh", timeout=20)
            if r.ok:
                o = r.json()
                tok = o.get("accessToken", "")
                if tok:
                    self.set_token(tok)
                    if self._auth:
                        self._auth.access_token = tok
                return ApiResult(True, r.status_code)
            return ApiResult(False, r.status_code, error=r.text)

        t = _RestThread(go)
        t.done.connect(self._on_refresh_done)
        t.start()

    def _on_refresh_done(self, res: ApiResult) -> None:
        if not res.ok:
            self.authExpired.emit()

    # ---- generic request with refresh retry -----------------------------
    def _request(self, method: str, path: str, **kwargs) -> ApiResult:
        url = f"{self.base_url}{path}"
        r = self._sess.request(method, url, timeout=30, **kwargs)
        if r.status_code == 401 and path != "/api/auth/refresh":
            self.refresh()
            # refresh is async; simple approach: retry once after short wait handled by caller
            # We instead do a synchronous retry loop below in _call.
        return self._wrap(r)

    def _wrap(self, r: requests.Response) -> ApiResult:
        try:
            data = r.json() if r.text.strip() else None
        except ValueError:
            data = {"raw": r.text}
        if r.ok:
            return ApiResult(True, r.status_code, data=data, raw=r.content)
        err = ""
        if isinstance(data, dict):
            err = data.get("message") or data.get("error") or ""
        if not err:
            err = r.text
        return ApiResult(False, r.status_code, data=data, error=err, raw=r.content)

    def _call(self, method: str, path: str, **kwargs) -> ApiResult:
        """Execute with one refresh retry on 401."""
        res = self._request(method, path, **kwargs)
        if res.status == 401 and path != "/api/auth/refresh":
            # wait briefly for an in-flight refresh then retry once
            import time
            time.sleep(0.6)
            res = self._request(method, path, **kwargs)
        return res

    # ---- chats -----------------------------------------------------------
    def load_chats(self, limit: int = 50) -> None:
        def go() -> ApiResult:
            res = self._call("GET", f"/api/chats?limit={limit}")
            if not res.ok:
                return res
            items = []
            for o in (res.data or {}).get("items", []) or []:
                items.append(Chat.from_json(o, self._auth.id if self._auth else ""))
            return ApiResult(True, res.status_code, data=items)

        t = _RestThread(go)
        t.done.connect(self._on_chats_done)
        t.start()

    def _on_chats_done(self, res: ApiResult) -> None:
        if res.ok:
            self.chatsLoaded.emit(res.data, "")
        else:
            self.chatsLoaded.emit([], res.error or f"HTTP {res.status}")

    def load_chat(self, chat_id: str) -> None:
        def go() -> ApiResult:
            res = self._call("GET", f"/api/chats/{chat_id}")
            if not res.ok:
                return res
            return ApiResult(True, res.status_code, data=Chat.from_json(res.data, self._auth.id if self._auth else ""))

        t = _RestThread(go)
        t.done.connect(lambda r: self._on_chat_done(r, chat_id))
        t.start()

    def _on_chat_done(self, res: ApiResult, chat_id: str) -> None:
        if res.ok:
            self.chatLoaded.emit(res.data, "")
        else:
            self.chatLoaded.emit(None, res.error or f"HTTP {res.status}")

    def mark_read(self, chat_id: str) -> None:
        def go() -> ApiResult:
            return self._call("POST", f"/api/chats/{chat_id}/read")

        t = _RestThread(go)
        t.start()

    # ---- messages --------------------------------------------------------
    def load_messages(self, chat_id: str, limit: int = 50, before: Optional[str] = None) -> None:
        def go() -> ApiResult:
            url = f"/api/chats/{chat_id}/messages?limit={limit}"
            if before:
                url += f"&before={before}"
            res = self._call("GET", url)
            if not res.ok:
                return res
            items = [Message.from_json(o, self._auth.id if self._auth else "") for o in (res.data or {}).get("items", []) or []]
            cursor = (res.data or {}).get("nextCursor", "")
            return ApiResult(True, res.status_code, data=(items, cursor))

        t = _RestThread(go)
        t.done.connect(self._on_messages_done)
        t.start()

    def _on_messages_done(self, res: ApiResult) -> None:
        if res.ok:
            items, cursor = res.data
            self.messagesLoaded.emit(items, cursor, "")
        else:
            self.messagesLoaded.emit([], None, res.error or f"HTTP {res.status}")

    def send_message(self, chat_id: str, body: str, reply_to: Optional[str] = None) -> None:
        payload: Dict[str, object] = {"body": body}
        if reply_to:
            payload["replyToMessageId"] = reply_to

        def go() -> ApiResult:
            res = self._call("POST", f"/api/chats/{chat_id}/messages", json=payload)
            if not res.ok:
                return res
            return ApiResult(True, res.status_code, data=Message.from_json(res.data, self._auth.id if self._auth else ""))

        t = _RestThread(go)
        t.done.connect(self._on_message_sent_done)
        t.start()

    def _on_message_sent_done(self, res: ApiResult) -> None:
        if res.ok:
            self.messageSent.emit(res.data, "")
        else:
            self.messageSent.emit(None, res.error or f"HTTP {res.status}")

    def delete_message(self, chat_id: str, message_id: str) -> None:
        def go() -> ApiResult:
            return self._call("DELETE", f"/api/chats/{chat_id}/messages/{message_id}")

        t = _RestThread(go)
        t.done.connect(lambda r: self._on_message_deleted_done(r, message_id))
        t.start()

    def _on_message_deleted_done(self, res: ApiResult, message_id: str) -> None:
        self.messageDeleted.emit(message_id, "" if res.ok else (res.error or f"HTTP {res.status}"))

    # ---- typing ----------------------------------------------------------
    def typing(self, chat_id: str) -> None:
        def go() -> ApiResult:
            return self._call("POST", f"/api/chats/{chat_id}/typing")

        t = _RestThread(go)
        t.start()

    # ---- SSE -------------------------------------------------------------
    def start_sse(self) -> None:
        if self._sse and self._sse.isRunning():
            return
        url = f"{self.notification_url}/api/events/stream?access_token={self._auth.access_token if self._auth else ''}"
        self._sse = _SseThread(url, {"Accept": "text/event-stream"})
        self._sse.event.connect(self.sseEvent.emit)
        self._sse.opened.connect(self.sseOpened.emit)
        self._sse.error.connect(self.sseError.emit)
        self._sse.start()

    def stop_sse(self) -> None:
        if self._sse:
            self._sse.stop()
            self._sse.wait(2000)
            self._sse = None

    # ---- users -----------------------------------------------------------
    def search_users(self, query: str) -> List[Dict]:
        res = self._call("GET", f"/api/users/search?q={query}")
        if not res.ok:
            return []
        return res.data or []
