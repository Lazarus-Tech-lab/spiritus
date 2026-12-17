"""Chat view: message list + input bar (Discord style)."""

from PyQt6.QtCore import QSize, Qt, pyqtSignal
from PyQt6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QPushButton, QScrollArea,
    QTextEdit, QVBoxLayout, QWidget,
)

from theme import (
    ACCENT, BG, PANEL, TEXT, TEXT_MUTED, apply,
)
from models import Chat, Message
from ui.message_bubble import MessageBubble


class ChatView(QFrame):
    send_message = pyqtSignal(str, str)  # chatId, body
    delete_message = pyqtSignal(str, str)  # chatId, messageId
    mark_read = pyqtSignal(str)          # chatId

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setObjectName("center")
        self.chat_id = ""
        self.self_id = ""
        self._messages: list = []

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)

        # Header
        self.header = QFrame()
        self.header.setObjectName("chatHeader")
        self.header.setFixedHeight(52)
        h = QHBoxLayout(self.header)
        h.setContentsMargins(14, 0, 12, 0)
        h.setSpacing(10)
        self.title_lbl = QLabel("Выберите чат")
        self.title_lbl.setObjectName("title")
        self.sub_lbl = QLabel("")
        self.sub_lbl.setObjectName("muted")
        self.sub_lbl.setVisible(False)
        info = QVBoxLayout()
        info.setContentsMargins(0, 0, 0, 0)
        info.setSpacing(1)
        info.addWidget(self.title_lbl)
        info.addWidget(self.sub_lbl)
        h.addLayout(info, 1)
        self.btn_members = QPushButton("\u263a \u0423\u0447\u0430\u0441\u0442\u043d\u0438\u043a\u0438")
        self.btn_members.setObjectName("iconBtn")
        self.btn_members.setFixedSize(32, 32)
        h.addWidget(self.btn_members)
        root.addWidget(self.header)

        # Message list
        self.scroll = QScrollArea()
        self.scroll.setWidgetResizable(True)
        self.scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.container = QWidget()
        self.container.setStyleSheet(f"background: {BG};")
        self.container_layout = QVBoxLayout(self.container)
        self.container_layout.setContentsMargins(0, 6, 0, 6)
        self.container_layout.setSpacing(0)
        self.container_layout.addStretch()
        self.scroll.setWidget(self.container)
        root.addWidget(self.scroll, 1)

        # Input bar
        self.input_bar = QFrame()
        self.input_bar.setObjectName("inputBar")
        self.input_bar.setFixedHeight(70)
        ib = QHBoxLayout(self.input_bar)
        ib.setContentsMargins(12, 8, 12, 8)
        ib.setSpacing(8)
        self.btn_attach = QPushButton("\ud83d\udcc4")
        self.btn_attach.setObjectName("iconBtn")
        self.btn_attach.setFixedSize(34, 34)
        self.edit = QTextEdit()
        self.edit.setPlaceholderText("\u041d\u0430\u043f\u0438\u0448\u0438\u0442\u0435 \u0441\u043e\u043e\u0431\u0449\u0435\u043d\u0438\u0435...")
        self.edit.setFixedHeight(40)
        self.edit.setAcceptRichText(False)
        self.btn_send = QPushButton("\u041e\u0442\u043f\u0440\u0430\u0432\u0438\u0442\u044c")
        self.btn_send.setObjectName("primary")
        self.btn_send.setFixedSize(96, 38)
        ib.addWidget(self.btn_attach)
        ib.addWidget(self.edit, 1)
        ib.addWidget(self.btn_send)
        root.addWidget(self.input_bar)

        self.edit.textChanged.connect(self._on_text_changed)
        self.edit.installEventFilter(self)
        self.btn_send.clicked.connect(self._send)
        self.btn_members.clicked.connect(self._toggle_members)

        self._update_send_state()
        self.members_visible = False

    def eventFilter(self, obj, event):
        from PyQt6.QtCore import QEvent
        if obj is self.edit and event.type() == QEvent.Type.KeyPress:
            key = event.key()
            if key in (Qt.Key.Key_Return, Qt.Key.Key_Enter) and not event.modifiers() & Qt.KeyboardModifier.ShiftModifier:
                self._send()
                return True
        return super().eventFilter(obj, event)

    def _on_text_changed(self):
        self._update_send_state()

    def _update_send_state(self):
        self.btn_send.setEnabled(bool(self.edit.toPlainText().strip()))

    def _send(self):
        body = self.edit.toPlainText().strip()
        if not body or not self.chat_id:
            return
        self.send_message.emit(self.chat_id, body)
        self.edit.clear()

    def _toggle_members(self):
        self.members_visible = not self.members_visible
        # handled by MainWindow
        self.btn_members.setText("\ud83e\uddd8\u200d\u2640\ufe0f \u0421\u043a\u0440\u044b\u0442\u044c" if self.members_visible else "\u263a \u0423\u0447\u0430\u0441\u0442\u043d\u0438\u043a\u0438")

    # ---- public API -----------------------------------------------------
    def set_chat(self, chat: Chat, self_id: str):
        self.chat_id = chat.id
        self.self_id = self_id
        self.title_lbl.setText(chat.display_title(self_id))
        self.sub_lbl.setVisible(chat.type in ("GROUP", "CHANNEL"))
        if chat.type in ("GROUP", "CHANNEL"):
            self.sub_lbl.setText(f"{chat.type} \u00b7 {chat.role}")
        self.clear_messages()
        self.mark_read.emit(chat.id)
        self.scroll.verticalScrollBar().setValue(self.scroll.verticalScrollBar().maximum())

    def clear_messages(self):
        while self.container_layout.count() > 1:
            item = self.container_layout.takeAt(0)
            if item and item.widget():
                item.widget().deleteLater()
        self._messages = []

    def add_message(self, message: Message, scroll=True):
        # remove trailing stretch, add bubble, re-add stretch
        stretch = self.container_layout.takeAt(self.container_layout.count() - 1)
        bubble = MessageBubble(message, self.self_id, self.container)
        self.container_layout.insertWidget(self.container_layout.count() - 1, bubble)
        self.container_layout.addItem(stretch)
        self._messages.append(message)
        if scroll:
            self.scroll.verticalScrollBar().setValue(self.scroll.verticalScrollBar().maximum())

    def add_messages(self, messages: list):
        for m in messages:
            self.add_message(m, scroll=False)
        self.scroll.verticalScrollBar().setValue(self.scroll.verticalScrollBar().maximum())

    def delete_message_row(self, message_id: str):
        for i in range(self.container_layout.count() - 1):
            w = self.container_layout.itemAt(i).widget()
            if isinstance(w, MessageBubble) and w.message.id == message_id:
                w.deleteLater()
                self.container_layout.removeItem(self.container_layout.itemAt(i))
                break

    def set_self_id(self, self_id: str):
        self.self_id = self_id
        for i in range(self.container_layout.count() - 1):
            w = self.container_layout.itemAt(i).widget()
            if isinstance(w, MessageBubble):
                w.message.is_self  # bubble already rendered; re-render would be needed
