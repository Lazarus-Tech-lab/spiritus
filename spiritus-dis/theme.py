"""Discord-inspired dark theme palette and stylesheets."""

from PyQt6.QtCore import QSize
from PyQt6.QtGui import QColor, QPalette
from PyQt6.QtWidgets import QApplication

# Discord palette
BG = "#2b2d31"            # app background
SIDEBAR = "#2b2d31"       # left sidebar
SIDEBAR_HOVER = "#3a3d43"
SIDEBAR_ACTIVE = "#40444b"
PANEL = "#23272a"         # darker panel (chat header / members)
PANEL_BORDER = "#3a3d43"
TEXT = "#dcddde"          # primary text
TEXT_MUTED = "#8e9297"    # secondary text
TEXT_LINK = "#00aff4"     # links
ACCENT = "#5865f2"        # blurple
ACCENT_HOVER = "#4752c4"
SELF_BG = "#5865f2"       # own message bubble
SELF_TEXT = "#ffffff"
OTHER_BG = "#2f3136"      # other message bubble
INPUT_BG = "#40444b"
INPUT_BORDER = "#3a3d43"
SCROLLBAR_BG = "#2b2d31"
DANGER = "#ed4245"
SUCCESS = "#3ba96d"


def apply(app: QApplication) -> None:
    app.setStyle("Fusion")
    pal = QPalette()
    pal.setColor(QPalette.ColorRole.Window, QColor(BG))
    pal.setColor(QPalette.ColorRole.WindowText, QColor(TEXT))
    pal.setColor(QPalette.ColorRole.Base, QColor(PANEL))
    pal.setColor(QPalette.ColorRole.AlternateBase, QColor(SIDEBAR))
    pal.setColor(QPalette.ColorRole.Text, QColor(TEXT))
    pal.setColor(QPalette.ColorRole.Button, QColor(SIDEBAR_HOVER))
    pal.setColor(QPalette.ColorRole.ButtonText, QColor(TEXT))
    pal.setColor(QPalette.ColorRole.Highlight, QColor(ACCENT))
    pal.setColor(QPalette.ColorRole.HighlightedText, QColor(TEXT))
    app.setPalette(pal)

    app.setStyleSheet(f"""
        QWidget {{
            background: {BG};
            color: {TEXT};
            font-family: 'Segoe UI', 'Arial', sans-serif;
            font-size: 13px;
        }}
        QLabel {{ color: {TEXT}; background: transparent; }}
        QLabel#muted {{ color: {TEXT_MUTED}; }}
        QLabel#title {{ color: {TEXT}; font-size: 16px; font-weight: 600; }}
        QLabel#small {{ color: {TEXT_MUTED}; font-size: 11px; }}

        QFrame#sidebar {{ background: {SIDEBAR}; border: none; }}
        QFrame#center {{ background: {BG}; }}
        QFrame#rightpanel {{ background: {PANEL}; border-left: 1px solid {PANEL_BORDER}; }}
        QFrame#chatHeader {{ background: {PANEL}; border-bottom: 1px solid {PANEL_BORDER}; }}
        QFrame#inputBar {{ background: {PANEL}; border-top: 1px solid {PANEL_BORDER}; }}

        QScrollBar:vertical {{
            background: {SCROLLBAR_BG};
            width: 12px;
            margin: 0;
        }}
        QScrollBar::handle:vertical {{
            background: {PANEL_BORDER};
            min-height: 60px;
            border-radius: 6px;
        }}
        QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0; }}

        QLineEdit, QTextEdit, QPlainTextEdit {{
            background: {INPUT_BG};
            border: 1px solid {INPUT_BORDER};
            border-radius: 8px;
            color: {TEXT};
            padding: 6px 10px;
            selection-background-color: {ACCENT};
        }}
        QLineEdit:focus, QTextEdit:focus, QPlainTextEdit:focus {{
            border: 1px solid {ACCENT};
        }}
        QPushButton {{
            background: {SIDEBAR_HOVER};
            border: 1px solid {INPUT_BORDER};
            border-radius: 8px;
            color: {TEXT};
            padding: 6px 14px;
        }}
        QPushButton:hover {{ background: {SIDEBAR_ACTIVE}; border-color: {ACCENT}; }}
        QPushButton:pressed {{ background: {ACCENT_HOVER}; }}
        QPushButton#primary {{
            background: {ACCENT};
            border: none;
        }}
        QPushButton#primary:hover {{ background: {ACCENT_HOVER}; }}
        QPushButton#danger {{ background: {DANGER}; border: none; color: #fff; }}
        QPushButton#danger:hover {{ background: #c43d41; }}
        QPushButton#iconBtn {{
            background: transparent; border: none; color: {TEXT_MUTED}; padding: 6px;
        }}
        QPushButton#iconBtn:hover {{ background: {SIDEBAR_HOVER}; color: {TEXT}; border-radius: 8px; }}
        QListWidget {{
            background: transparent;
            border: none;
            outline: none;
        }}
        QListWidget::item {{
            background: transparent;
            border-radius: 8px;
            padding: 6px 10px;
            margin: 2px 4px;
        }}
        QListWidget::item:selected {{
            background: {ACCENT};
            color: #fff;
        }}
        QListWidget::item:hover {{ background: {SIDEBAR_HOVER}; }}
        QMenu {{ background: {PANEL}; border: 1px solid {PANEL_BORDER}; color: {TEXT}; }}
        QMenu::item:selected {{ background: {ACCENT}; }}
    """)
