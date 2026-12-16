"""Left sidebar: server list + direct message chat list (Discord style)."""

from PyQt6.QtCore import QSize, Qt, pyqtSignal
from PyQt6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QListWidget, QListWidgetItem,
    QPushButton, QVBoxLayout, QWidget,
)

from theme import ACCENT, BG, SIDEBAR, SIDEBAR_ACTIVE, TEXT, TEXT_MUTED
from models import Chat


class ChatListItem(QWidget):
    """One chat entry in the sidebar list."""

    clicked = pyqtSignal(str)  # chatId

    def __init__(self, chat: Chat, self_id: str, parent=None):
        super().__init__(parent)
        self.chat_id = chat.id
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setStyleSheet("""
            QWidget { background: transparent; border: none; border-radius: 8px; }
            QWidget:hover { background: #3a3d43; }
            QLabel#name { color: #dcddde; font-size: 13px; font-weight: 500; background: transparent; }
            QLabel#muted { color: #8e9297; font-size: 11px; background: transparent; }
            QLabel#badge {
                background: #5865f2; color: #fff; font-size: 10px; font-weight: 700;
                border-radius: 8px; padding: 1px 6px; background: transparent;
            }
        """)

        root = QHBoxLayout(self)
        root.setContentsMargins(10, 6, 8, 6)
        root.setSpacing(8)

        avatar = QLabel(self._initials(chat.display_title(self_id)))
        avatar.setFixedSize(32, 32)
        avatar.setStyleSheet(
            "background: #40444b; border-radius: 16px; color: #fff; font-weight: 700; "
            "font-size: 13px; qproperty-alignment: AlignCenter;"
        )
        root.addWidget(avatar)

        info = QVBoxLayout()
        info.setContentsMargins(0, 0, 0, 0)
        info.setSpacing(1)
        name = QLabel(chat.display_title(self_id))
        name.setObjectName("name")
        last = QLabel("")
        last.setObjectName("muted")
        if chat.last_message and chat.last_message.body:
            last.setText(chat.last_message.body[:36])
        info.addWidget(name)
        info.addWidget(last)
        root.addLayout(info, 1)

        if chat.unread_count:
            badge = QLabel(str(chat.unread_count))
            badge.setObjectName("badge")
            badge.setAlignment(Qt.AlignmentFlag.AlignCenter)
            root.addWidget(badge, 0, Qt.AlignmentFlag.AlignVCenter)
        else:
            root.addSpacing(18)

    def mouseReleaseEvent(self, event):
        if event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit(self.chat_id)
        super().mouseReleaseEvent(event)

    @staticmethod
    def _initials(name: str) -> str:
        parts = [p for p in name.split() if p]
        if not parts:
            return "?"
        if len(parts) == 1:
            return parts[0][:2].upper()
        return (parts[0][0] + parts[-1][0]).upper()


class Sidebar(QFrame):
    chat_selected = pyqtSignal(object)  # Chat

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setObjectName("sidebar")
        self.setFixedWidth(250)
        self.setStyleSheet(f"QFrame#sidebar {{ background: {BG}; }}")

        root = QVBoxLayout(self)
        root.setContentsMargins(0, 0, 0, 0)
        root.setSpacing(0)

        # Top: server / app brand
        brand = QFrame()
        brand.setFixedHeight(60)
        brand.setStyleSheet("background: #23272a;")
        bl = QHBoxLayout(brand)
        bl.setContentsMargins(14, 0, 10, 0)
        ico = QLabel("S")
        ico.setStyleSheet("color: #5865f2; font-weight: 800; font-size: 22px; background: transparent;")
        bl.addWidget(ico)
        bl.addWidget(QLabel("spiritus"), 0)
        bl.addStretch()
        root.addWidget(brand)

        # Direct messages section
        sec = QFrame()
        sec.setStyleSheet("background: transparent;")
        ssl = QVBoxLayout(sec)
        ssl.setContentsMargins(12, 10, 8, 6)
        ssl.setSpacing(6)
        hdr = QLabel("\u041b\u0438\u0447\u043d\u044b\u0435 \u0441\u043e\u043e\u0431\u0449\u0435\u043d\u0438\u044f")
        hdr.setStyleSheet("color: #8e9297; font-size: 11px; font-weight: 700; letter-spacing: 1px; background: transparent;")
        ssl.addWidget(hdr)

        self.list = QListWidget()
        self.list.setStyleSheet("QListWidget { background: transparent; border: none; outline: none; }")
        self.list.itemClicked.connect(self._item_clicked)
        ssl.addWidget(self.list, 1)
        root.addWidget(sec, 1)

        # Bottom controls
        bottom = QFrame()
        bottom.setFixedHeight(70)
        bottom.setStyleSheet("background: #23272a; border-top: 1px solid #3a3d43;")
        bl2 = QHBoxLayout(bottom)
        bl2.setContentsMargins(10, 0, 10, 0)
        btn_new = QPushButton("\ud83d\udcc3 \u041d\u043e\u0432\u044b\u0439")
        btn_new.setFixedHeight(32)
        btn_new.setStyleSheet("background: #40444b; border: 1px solid #3a3d43; color: #fff; border-radius: 6px; font-size: 11px; padding: 0 8px;")
        bl2.addWidget(btn_new)
        bl2.addStretch()
        btn_prof = QPushButton("\u2630")
        btn_prof.setFixedSize(34, 34)
        btn_prof.setStyleSheet("background: #40444b; border: 1px solid #3a3d43; color: #fff; border-radius: 17px; font-size: 14px;")
        bl2.addWidget(btn_prof)
        root.addWidget(bottom)

        self._items = {}

    def _item_clicked(self, item: QListWidgetItem):
        chat_id = item.data(Qt.ItemDataRole.UserRole)
        chat = self._items.get(chat_id)
        if chat:
            self.chat_selected.emit(chat)

    def set_chats(self, chats: list, self_id: str):
        self.list.clear()
        self._items = {}
        for c in chats:
            w = ChatListItem(c, self_id)
            item = QListWidgetItem()
            item.setData(Qt.ItemDataRole.UserRole, c.id)
            item.setSizeHint(QSize(self.list.width(), 56))
            self.list.addItem(item)
            self.list.setItemWidget(item, w)
            self._items[c.id] = c
            w.clicked.connect(lambda cid=c.id, ch=c: self._select_by_id(cid, ch))

    def _select_by_id(self, chat_id, chat):
        self.chat_selected.emit(chat)

    def highlight(self, chat_id: str):
        for i in range(self.list.count()):
            item = self.list.item(i)
            if item.data(Qt.ItemDataRole.UserRole) == chat_id:
                self.list.setCurrentItem(item)
                break
