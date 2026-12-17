"""Main window: Discord-style layout (sidebar | chat | members)."""

from PyQt6.QtCore import QSize, Qt
from PyQt6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QMainWindow, QMessageBox, QSplitter,
    QStackedWidget, QWidget,
)

from api import ApiClient
from theme import apply
from ui.chat_view import ChatView
from ui.login_dialog import LoginDialog
from ui.sidebar import Sidebar


class MainWindow(QMainWindow):
    def __init__(self, api: ApiClient):
        super().__init__()
        self.api = api
        self.setWindowTitle("spiritus")
        self.resize(1100, 700)

        self.stack = QStackedWidget()
        self.setCentralWidget(self.stack)

        # Login page
        self.login = LoginDialog()
        self.stack.addWidget(self.login)

        # Main shell (hidden until login)
        self.shell = QWidget()
        sh = QHBoxLayout(self.shell)
        sh.setContentsMargins(0, 0, 0, 0)
        sh.setSpacing(0)

        self.sidebar = Sidebar()
        self.splitter = QSplitter(Qt.Orientation.Horizontal)
        self.splitter.addWidget(self.sidebar)

        self.chat_view = ChatView()
        self.splitter.addWidget(self.chat_view)
        self.splitter.setStretchFactor(1, 1)
        self.splitter.setSizes([250, 850])

        sh.addWidget(self.splitter)

        self.right_panel = QFrame()
        self.right_panel.setFixedWidth(0)
        self.right_panel.setStyleSheet("background: #23272a; border-left: 1px solid #3a3d43;")
        rp = QHBoxLayout(self.right_panel)
        rp.setContentsMargins(0, 0, 0, 0)
        rp.addWidget(QLabel("Участники"), 0)
        rp.addStretch()
        sh.addWidget(self.right_panel)

        self.stack.addWidget(self.shell)

        # Wiring
        self.login.login_requested.connect(self._do_login)
        self.login.register_requested.connect(self._do_register)
        self.api.loggedIn.connect(self._on_logged_in)
        self.api.authExpired.connect(self._on_auth_expired)
        self.api.error.connect(self._show_error)
        self.api.chatsLoaded.connect(self._on_chats_loaded)
        self.api.messagesLoaded.connect(self._on_messages_loaded)
        self.api.messageSent.connect(self._on_message_sent)
        self.api.messageDeleted.connect(self._on_message_deleted)
        self.api.sseEvent.connect(self._on_sse_event)

        self.chat_view.send_message.connect(self.api.send_message)
        self.chat_view.delete_message.connect(self.api.delete_message)
        self.chat_view.mark_read.connect(self.api.mark_read)
        self.sidebar.chat_selected.connect(self._select_chat)

        self.current_chat = None
        self.self_id = ""

        self.stack.setCurrentIndex(0)

    # ---- auth -----------------------------------------------------------
    def _do_login(self, user, pwd, api_url, notif_url):
        self.api.set_base_urls(api_url, notif_url)
        self.login.set_authenticating(True)
        self.api.login(user, pwd)

    def _do_register(self, user, disp, pwd, api_url, notif_url):
        self.api.set_base_urls(api_url, notif_url)
        self.login.set_authenticating(True)
        self.api.register(user, disp, pwd)

    def _on_logged_in(self, auth, error):
        self.login.set_authenticating(False)
        if error:
            self.login._show_error(error or "Ошибка входа")
            return
        self.self_id = auth.id
        self.chat_view.set_self_id(auth.id)
        self.api.start_sse()
        self.api.load_chats()
        self.stack.setCurrentIndex(1)

    def _on_auth_expired(self):
        self.stack.setCurrentIndex(0)
        self.login._show_error("Сессия истекла. Войдите ещё раз.")

    # ---- chats ----------------------------------------------------------
    def _on_chats_loaded(self, chats, error):
        if error:
            self._show_error(error)
            return
        self.sidebar.set_chats(chats, self.self_id)
        if chats:
            self._select_chat(chats[0])

    def _select_chat(self, chat):
        self.current_chat = chat
        self.sidebar.highlight(chat.id)
        self.chat_view.set_chat(chat, self.self_id)
        self.api.load_messages(chat.id)

    # ---- messages -------------------------------------------------------
    def _on_messages_loaded(self, messages, cursor, error):
        if error:
            self._show_error(error)
            return
        self.chat_view.add_messages(messages)

    def _on_message_sent(self, message, error):
        if error:
            self._show_error(error)
            return
        self.chat_view.add_message(message)

    def _on_message_deleted(self, message_id, error):
        if not error:
            self.chat_view.delete_message_row(message_id)

    # ---- SSE ------------------------------------------------------------
    def _on_sse_event(self, event: dict):
        etype = event.get("type")
        if etype == "message.new":
            msg = event.get("message", {})
            chat_id = msg.get("chatId")
            from models import Message
            m = Message.from_json(msg, self.self_id)
            if self.current_chat and self.current_chat.id == chat_id:
                self.chat_view.add_message(m)
            # unread badge update
            self.api.load_chats()
        elif etype == "chat.created" or etype == "chat.updated":
            self.api.load_chats()

    def _show_error(self, text: str):
        if not text:
            return
        QMessageBox.warning(self, "spiritus", text)
