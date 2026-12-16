"""Discord-style message bubble row."""

from PyQt6.QtCore import Qt, QSize
from PyQt6.QtGui import QColor
from PyQt6.QtWidgets import (
    QFrame, QHBoxLayout, QLabel, QVBoxLayout, QWidget,
)

from theme import (
    ACCENT, BG, OTHER_BG, PANEL, SELF_BG, SELF_TEXT, TEXT, TEXT_MUTED,
)
from models import Message


class MessageBubble(QFrame):
    """A single chat message row styled like Discord."""

    def __init__(self, message: Message, self_id: str, parent=None):
        super().__init__(parent)
        self.message = message
        self.self_id = self_id
        self.setObjectName("messageRow")
        self.setStyleSheet(f"""
            QFrame#messageRow {{ background: transparent; border: none; }}
            QLabel#name {{ color: {TEXT}; font-weight: 600; font-size: 12px; background: transparent; }}
            QLabel#time {{ color: {TEXT_MUTED}; font-size: 10px; background: transparent; }}
            QLabel#body {{ color: {TEXT}; background: transparent; font-size: 13px; }}
            QLabel#reactions {{ color: {TEXT_MUTED}; font-size: 11px; background: transparent; }}
        """)

        is_self = message.sender_id == self_id

        root = QHBoxLayout(self)
        root.setContentsMargins(8, 4, 8, 4)
        root.setSpacing(8)

        # Avatar (small circle)
        avatar = QLabel()
        avatar.setFixedSize(28, 28)
        avatar.setStyleSheet(
            f"background: {ACCENT}; border-radius: 14px; color: #fff; "
            f"font-weight: 700; font-size: 13px; qproperty-alignment: AlignCenter;"
        )
        avatar.setText(self._initials(message.sender_name or message.sender_id))

        # Content column
        col = QVBoxLayout()
        col.setContentsMargins(0, 0, 0, 0)
        col.setSpacing(2)

        meta = QHBoxLayout()
        meta.setContentsMargins(0, 0, 0, 0)
        meta.setSpacing(6)

        name_lbl = QLabel(message.sender_name or message.sender_id)
        name_lbl.setObjectName("name")
        name_lbl.setVisible(not is_self)

        time_lbl = QLabel(self._short_time(message.created_at))
        time_lbl.setObjectName("time")

        if not is_self:
            meta.addWidget(name_lbl)
        meta.addStretch()
        meta.addWidget(time_lbl)

        # Bubble
        bubble = QLabel(message.body or "")
        bubble.setObjectName("body")
        bubble.setWordWrap(True)
        bubble.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        if is_self:
            bubble.setStyleSheet(
                f"QLabel#body {{ color: {SELF_TEXT}; background: {SELF_BG}; border-radius: 10px; "
                f"padding: 6px 10px; }} QLabel#time {{ color: #c7ccd1; }}"
            )
        else:
            bubble.setStyleSheet(
                f"QLabel#body {{ color: {TEXT}; background: {OTHER_BG}; border-radius: 10px; "
                f"padding: 6px 10px; }}"
            )

        reactions = QLabel(self._reactions_text(message))
        reactions.setObjectName("reactions")
        reactions.setVisible(bool(message.reactions))

        col.addLayout(meta)
        col.addWidget(bubble)
        col.addWidget(reactions)

        if is_self:
            root.addWidget(avatar)
            root.addStretch()
            root.addLayout(col, 0)
            col.setContentsMargins(0, 0, 0, 0)
            # right-align bubble row by giving bubble a max width via layout
        else:
            root.addWidget(avatar)
            root.addLayout(col, 1)

    @staticmethod
    def _initials(name: str) -> str:
        parts = [p for p in name.split() if p]
        if not parts:
            return "?"
        if len(parts) == 1:
            return parts[0][:2].upper()
        return (parts[0][0] + parts[-1][0]).upper()

    @staticmethod
    def _short_time(ts: str) -> str:
        if not ts:
            return ""
        try:
            # ISO-8601 -> HH:MM
            t = ts.replace("Z", "+00:00")
            from datetime import datetime
            dt = datetime.fromisoformat(t)
            return dt.strftime("%H:%M")
        except Exception:
            return ts[-5:] if len(ts) >= 5 else ts

    @staticmethod
    def _reactions_text(message: Message) -> str:
        if not message.reactions:
            return ""
        parts = []
        for r in message.reactions:
            mark = " \u2705" if r.mine else ""
            parts.append(f"{r.emoji} {r.count}{mark}")
        return "  ".join(parts)
