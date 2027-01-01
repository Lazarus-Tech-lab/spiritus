#!/usr/bin/env python3
"""#736: проверка совместимости Bot API Spiritus с библиотеками Telegram.

Драйвер играет роль пользователя через REST API приложения: регистрируется, создаёт бота у @botfather,
включает inline, запускает бота на выбранной библиотеке дочерним процессом и прогоняет сценарии,
проверяя полученные сообщения, кнопки, файлы и ответы. Любая ошибка внутри бота (он печатает BOT_ERROR)
— тоже провал: библиотека не смогла разобрать ответ сервера.

Запуск: python3 driver.py [ptb aiogram telegraf grammy]  (без аргументов — все четыре).
Окружение: SPIRITUS_URL (https://nginx), SPIRITUS_CA (путь к cert.pem сервера).
"""
import hashlib
import json
import os
import re
import secrets
import ssl
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

URL = os.environ.get("SPIRITUS_URL", "https://nginx").rstrip("/")
CA = os.environ.get("SPIRITUS_CA", "/certs/server.crt")
CTX = ssl.create_default_context(cafile=CA)
BOTFATHER_ID = "00000000-0000-0000-0000-000000000002"  # domain/BotFather.ID
TOKEN_RE = re.compile(r"(\d+:[A-Za-z0-9_-]{35})")
HERE = os.path.dirname(os.path.abspath(__file__))
LIBS = {
    "ptb": ["python3", "-u", os.path.join(HERE, "python", "ptb_bot.py")],
    "aiogram": ["python3", "-u", os.path.join(HERE, "python", "aiogram_bot.py")],
    "telegraf": ["node", os.path.join(HERE, "node", "telegraf_bot.js")],
    "grammy": ["node", os.path.join(HERE, "node", "grammy_bot.js")],
}


class Fail(Exception):
    pass


def http(method, path, token=None, body=None, raw=None, ctype=None, timeout=60):
    """Запрос к серверу; возвращает (status, bytes)."""
    data, headers = None, {}
    if body is not None:
        data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
    elif raw is not None:
        data, headers["Content-Type"] = raw, ctype
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(URL + path, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, context=CTX, timeout=timeout) as r:
            return r.status, r.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def api(method, path, token=None, body=None, expect=(200, 201), **kw):
    status, data = http(method, path, token, body, **kw)
    if status not in expect:
        raise Fail(f"{method} {path} -> {status}: {data[:300]!r}")
    return json.loads(data) if data else None


def wait(what, fn, timeout=20.0, step=0.3):
    """Повторяет fn() до непустого результата."""
    deadline = time.time() + timeout
    while True:
        value = fn()
        if value:
            return value
        if time.time() > deadline:
            raise Fail("не дождались: " + what)
        time.sleep(step)


class User:
    def __init__(self):
        self.username = "cu" + secrets.token_hex(5)
        b = api("POST", "/api/auth/register", body={"username": self.username, "displayName": "Compat",
                                                     "password": secrets.token_urlsafe(18)})
        self.token, self.id = b["accessToken"], b["id"]

    def direct_chat(self, user_id):
        return api("POST", "/api/chats", self.token, {"type": "DIRECT", "participantIds": [user_id]})["id"]

    def messages(self, chat):
        return api("GET", f"/api/chats/{chat}/messages?limit=100", self.token)["items"]

    def send(self, chat, text=None, attachments=None):
        body = {"body": text or "", "nonce": str(uuid.uuid4())}
        if attachments:
            body["attachmentIds"] = attachments
        return api("POST", f"/api/chats/{chat}/messages", self.token, body)

    def from_user(self, chat, sender, pred, what, timeout=20.0):
        """Ждёт сообщение от sender, удовлетворяющее pred."""
        return wait(what, lambda: next((m for m in self.messages(chat)
                                        if m["senderId"] == sender and pred(m)), None), timeout)


def botfather_say(user, chat, text):
    before = {m["id"] for m in user.messages(chat)}
    user.send(chat, text)
    return user.from_user(chat, BOTFATHER_ID, lambda m: m["id"] not in before, "ответ @botfather на " + text)


def botfather_press(user, chat, msg, prefix):
    data = next(b["callback_data"] for row in msg["replyMarkup"]["inline_keyboard"] for b in row
                if b.get("callback_data", "").startswith(prefix))
    before = {m["id"] for m in user.messages(chat)}
    api("POST", f"/api/chats/{chat}/messages/{msg['id']}/callback", user.token, {"data": data})
    return user.from_user(chat, BOTFATHER_ID, lambda m: m["id"] not in before, "ответ @botfather на кнопку " + prefix)


def create_bot(user, lib):
    """@botfather: /newbot → имя → username → токен; /setinline → подсказка."""
    chat = user.direct_chat(BOTFATHER_ID)
    username = f"c{lib}{secrets.token_hex(3)}_bot"
    botfather_say(user, chat, "/newbot")
    botfather_say(user, chat, f"Compat {lib}")
    msg = botfather_say(user, chat, username)
    m = TOKEN_RE.search(msg["body"])
    if not m:
        raise Fail("в ответе @botfather нет токена: " + msg["body"][:200])
    pick = botfather_say(user, chat, "/setinline")
    botfather_press(user, chat, pick, "bf:inline:")
    if "включён" not in botfather_say(user, chat, "Запрос…")["body"]:
        raise Fail("/setinline не включил inline-режим")
    found = api("GET", "/api/users/search?q=" + urllib.parse.quote(username), user.token)
    bot_id = next(u["id"] for u in found if u["username"] == username)
    return m.group(1), username, bot_id


class BotProcess:
    def __init__(self, lib, token):
        env = dict(os.environ, BOT_TOKEN=token, SPIRITUS_URL=URL, SPIRITUS_CA=CA)
        self.proc = subprocess.Popen(LIBS[lib], env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        self.lines, self.lib = [], lib
        threading.Thread(target=self._pump, daemon=True).start()

    def _pump(self):
        for line in self.proc.stdout:
            line = line.rstrip()
            self.lines.append(line)
            print(f"    [{self.lib}] {line}", flush=True)

    def check(self):
        errors = [line for line in self.lines if "BOT_ERROR" in line]
        if errors:
            raise Fail("ошибка внутри бота: " + errors[0])
        if self.proc.poll() is not None:
            raise Fail(f"процесс бота завершился с кодом {self.proc.returncode}")

    def stop(self):
        self.proc.terminate()
        try:
            self.proc.wait(10)
        except subprocess.TimeoutExpired:
            self.proc.kill()


# ------------------------------------------------------------------ сценарии

def scenario_echo(ctx):
    text = f"hello {ctx['lib']} <&> {secrets.token_hex(2)}"
    sent = ctx["user"].send(ctx["chat"], text)
    reply = ctx["user"].from_user(ctx["chat"], ctx["bot_id"], lambda m: text in (m["body"] or ""), "эхо")
    if reply.get("replyToMessageId") != sent["id"]:
        raise Fail(f"эхо не ответом на сообщение: replyToMessageId={reply.get('replyToMessageId')}")
    if "echo" not in reply["body"]:
        raise Fail("в эхе нет HTML-части: " + reply["body"])


def scenario_buttons(ctx):
    user, chat = ctx["user"], ctx["chat"]
    user.send(chat, "/buttons")
    msg = user.from_user(chat, ctx["bot_id"], lambda m: m.get("replyMarkup") and m["body"] == "Выбор", "сообщение с кнопками")
    datas = [b.get("callback_data") for row in msg["replyMarkup"]["inline_keyboard"] for b in row]
    if datas != ["pick:A", "pick:B"]:
        raise Fail(f"кнопки не те: {datas}")
    answer = api("POST", f"/api/chats/{chat}/messages/{msg['id']}/callback", user.token, {"data": "pick:B"})
    if (answer or {}).get("text") != "got pick:B":
        raise Fail(f"answerCallbackQuery не дошёл: {answer}")
    wait("editMessageText после колбэка",
         lambda: (m := api("GET", f"/api/chats/{chat}/messages/{msg['id']}", user.token))["body"] == "picked B"
         and not (m.get("replyMarkup") or {}).get("inline_keyboard"))


def scenario_inline(ctx):
    user = ctx["user"]
    q = "query " + secrets.token_hex(2)
    res = api("GET", "/api/inline?" + urllib.parse.urlencode(
        {"botUsername": ctx["username"], "q": q, "chatId": ctx["chat"]}), user.token)
    results = res.get("results") or []
    if not results or results[0].get("id") != "r1" or (results[0].get("message") or {}).get("text") != q.upper():
        raise Fail(f"inline-результаты не те: {res}")
    if results[0].get("title") != "Upper":
        raise Fail(f"нет title: {results[0]}")
    sent = api("POST", "/api/inline/send", user.token,
               {"queryId": res["queryId"], "resultId": "r1", "chatId": ctx["chat"]})
    if (sent.get("viaBot") or {}).get("username") != ctx["username"] or sent["body"] != q.upper():
        raise Fail(f"отправка inline-результата: {sent}")
    # #740: медиа-результат по file_id (кеш-вариант document) и chosen_inline_result для всех библиотек
    q2 = "query " + secrets.token_hex(2)
    res2 = api("GET", "/api/inline?" + urllib.parse.urlencode(
        {"botUsername": ctx["username"], "q": q2, "chatId": ctx["chat"]}), user.token)
    doc = next((r for r in res2.get("results") or [] if r.get("id") == "r2"), None)
    if not doc or doc.get("type") != "document":
        raise Fail(f"нет медиа-результата r2 (document): {res2}")
    sent2 = api("POST", "/api/inline/send", user.token,
                {"queryId": res2["queryId"], "resultId": "r2", "chatId": ctx["chat"]})
    if (sent2.get("viaBot") or {}).get("username") != ctx["username"] or not sent2.get("attachments"):
        raise Fail(f"отправка медиа-результата: {sent2}")
    # chosen_inline_result приходит боту асинхронно: спрашиваем /chosen, пока не увидим r2 (ответы бота — не чаще раза в секунду)
    want, seen, last = "chosen:r2:" + q2, set(), None
    for _ in range(6):
        time.sleep(1.2)  # лимит бота на sendMessage в один чат
        user.send(ctx["chat"], "/chosen")
        reply = user.from_user(ctx["chat"], ctx["bot_id"],
                               lambda m: (m["body"] or "").startswith("chosen:") and m["id"] not in seen,
                               "ответ бота на /chosen", timeout=30)
        seen.add(reply["id"])
        last = reply["body"]
        if last == want:
            break
    else:
        raise Fail(f"chosen_inline_result: {last} (ожидали {want})")


def scenario_files(ctx):
    user, chat = ctx["user"], ctx["chat"]
    data = secrets.token_bytes(70_000)
    boundary = "----compat" + secrets.token_hex(8)
    raw = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"sample.bin\"\r\n"
           f"Content-Type: application/octet-stream\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    att = api("POST", "/api/attachments", user.token, raw=raw, ctype="multipart/form-data; boundary=" + boundary)
    user.send(chat, None, [att["id"]])
    digest = hashlib.sha256(data).hexdigest()
    reply = user.from_user(chat, ctx["bot_id"], lambda m: m.get("attachments"), "файл от бота", timeout=30)
    if ("sha256:" + digest) not in (reply["body"] or ""):
        raise Fail(f"бот получил другие байты: {reply['body']} (ожидали {digest})")
    back = reply["attachments"][0]
    if back["fileName"] != "back-sample.bin":
        raise Fail(f"имя файла: {back['fileName']}")
    status, content = http("GET", f"/api/attachments/{back['id']}/content", user.token)
    if status != 200 or content != data:
        raise Fail(f"файл от бота не совпал: HTTP {status}, {len(content)} байт")


def scenario_edit_delete(ctx):
    user, chat, bot = ctx["user"], ctx["chat"], ctx["bot_id"]
    user.send(chat, "/edit")
    wait("editMessageText v1 -> v2", lambda: next((m for m in user.messages(chat)
                                                   if m["senderId"] == bot and m["body"] == "v2" and m.get("editedAt")), None))
    time.sleep(1.2)  # «v1» — sendMessage в этот чат: следующий не раньше чем через секунду (лимит, иначе 429)
    user.send(chat, "/delete")
    done = user.from_user(chat, bot, lambda m: (m["body"] or "").startswith("deleted:"), "подтверждение удаления", timeout=30)
    seq = int(done["body"].split(":", 1)[1])
    gone = [m for m in user.messages(chat) if m.get("chatSeq") == seq and not m.get("deleted")]
    if gone:
        raise Fail(f"сообщение {seq} не удалено: {gone[0]}")


def scenario_commands(ctx):
    cmds = api("GET", f"/api/chats/{ctx['chat']}/bot-commands", ctx["user"].token)
    names = sorted(c["command"] for c in cmds)
    if names != ["buttons", "delete", "edit"]:
        raise Fail(f"setMyCommands: {names}")


def scenario_channel(ctx):
    """#698: бота добавили админом в канал -> my_chat_member -> бот публикует пост (только aiogram)."""
    user = ctx["user"]
    reader = User()
    channel = api("POST", "/api/chats", user.token,
                  {"type": "CHANNEL", "title": "compat " + secrets.token_hex(2), "participantIds": [reader.id]})["id"]
    api("POST", f"/api/chats/{channel}/participants", user.token, {"userId": ctx["bot_id"], "role": "ADMIN"})
    post = user.from_user(channel, ctx["bot_id"], lambda m: (m["body"] or "").startswith("joined:"),
                          "пост бота после my_chat_member")
    if post["body"] != "joined:administrator":
        raise Fail("my_chat_member: ожидали joined:administrator, получили " + str(post["body"]))


scenario_channel.only = {"aiogram"}

SCENARIOS = [("команды (setMyCommands)", scenario_commands), ("эхо + reply + HTML", scenario_echo),
             ("кнопки + callback", scenario_buttons), ("файлы туда-обратно", scenario_files),
             ("inline (+медиа, chosen)", scenario_inline), ("правка/удаление", scenario_edit_delete),
             ("канал: my_chat_member + пост бота", scenario_channel)]


def wait_stack():
    def ready():
        status, _ = http("GET", "/api/auth/sessions")
        return status in (401, 403)
    wait("запуск spiritus-app за nginx", lambda: _safe(ready), timeout=240, step=2)


def _safe(fn):
    try:
        return fn()
    except (OSError, urllib.error.URLError):
        return False


def run_lib(lib):
    user = User()
    token, username, bot_id = create_bot(user, lib)
    wait("getMe через bot-api", lambda: _safe(lambda: http("GET", f"/bot{token}/getMe")[0] == 200), timeout=60, step=1)
    ctx = {"lib": lib, "user": user, "username": username, "bot_id": bot_id, "chat": user.direct_chat(bot_id)}
    bot = BotProcess(lib, token)
    results = []
    try:
        wait(f"{lib}: бот запустился (READY)", lambda: (bot.check(), any(l.startswith("READY") for l in bot.lines))[1],
             timeout=60)
        for name, fn in SCENARIOS:
            if lib not in getattr(fn, "only", {lib}):
                continue
            try:
                fn(ctx)
                time.sleep(1.2)  # лимит sendMessage: 1 в секунду на личный чат
                bot.check()
                results.append((name, None))
            except Fail as e:
                results.append((name, str(e)))
    except Fail as e:
        results.append(("запуск", str(e)))
    finally:
        bot.stop()
    return results


def main(argv):
    if argv == ["versions"]:  # установленные версии с транзитивными зависимостями (для requirements.txt)
        subprocess.run([sys.executable, "-m", "pip", "freeze"], check=True)
        return 0
    libs = argv or list(LIBS)
    unknown = [lib for lib in libs if lib not in LIBS]
    if unknown:
        print("неизвестные библиотеки:", unknown, "— доступны:", list(LIBS))
        return 2
    wait_stack()
    failed = 0
    report = []
    for lib in libs:
        print(f"== {lib}", flush=True)
        try:
            results = run_lib(lib)
        except Fail as e:
            results = [("подготовка", str(e))]
        for name, err in results:
            report.append(f"{'OK  ' if err is None else 'FAIL'} {lib:9} {name}" + ("" if err is None else f": {err}"))
            failed += err is not None
    print("\n".join(["", "== итог"] + report), flush=True)
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
