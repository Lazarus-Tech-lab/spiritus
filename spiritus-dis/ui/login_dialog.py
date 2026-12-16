"""Login / register dialog."""

from PyQt6.QtCore import Qt, pyqtSignal
from PyQt6.QtWidgets import (
    QCheckBox, QDialog, QDialogButtonBox, QHBoxLayout, QLabel,
    QLineEdit, QPushButton, QVBoxLayout, QWidget,
)

from theme import ACCENT, BG, PANEL, TEXT, TEXT_MUTED


class LoginDialog(QDialog):
    login_requested = pyqtSignal(str, str, str, str)   # username, password, api_url, notif_url
    register_requested = pyqtSignal(str, str, str, str, str)  # username, display_name, password, api_url, notif_url

    def __init__(self, parent=None):
        super().__init__(parent)
        self.setWindowTitle("spiritus \u2014 \u0412\u0445\u043e\u0434")
        self.setFixedSize(400, 430)
        self.setStyleSheet(f"QDialog {{ background: {BG}; }}")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 32, 32, 32)
        root.setSpacing(20)

        title = QLabel("DISCORD STYLE")
        title.setStyleSheet("color: #5865f2; font-size: 11px; font-weight: 800; letter-spacing: 2px; background: transparent;")
        root.addWidget(title)

        brand = QLabel("spiritus")
        brand.setStyleSheet("color: #fff; font-size: 34px; font-weight: 800; background: transparent;")
        root.addWidget(brand)

        self.mode_login = True

        form = QWidget()
        form.setStyleSheet(f"background: {PANEL}; border: 1px solid #3a3d43; border-radius: 10px;")
        fl = QVBoxLayout(form)
        fl.setContentsMargins(20, 16, 20, 16)
        fl.setSpacing(12)

        self.in_api = QLineEdit("http://localhost:8080")
        self.in_api.setPlaceholderText("API сервер (http://host:8080)")
        self.in_notif = QLineEdit("http://localhost:8081")
        self.in_notif.setPlaceholderText("Сервер уведомлений (http://host:8081)")
        self.in_user = QLineEdit()
        self.in_user.setPlaceholderText("Имя пользователя")
        self.in_pass = QLineEdit()
        self.in_pass.setPlaceholderText("Пароль")
        self.in_pass.setEchoMode(QLineEdit.EchoMode.Password)
        self.in_display = QLineEdit()
        self.in_display.setPlaceholderText("Отображаемое имя")
        self.in_display.setVisible(False)

        fl.addWidget(QLabel("Сервер"))
        fl.addWidget(self.in_api)
        fl.addWidget(self.in_notif)
        fl.addWidget(self.in_user)
        fl.addWidget(self.in_pass)
        fl.addWidget(self.in_display)
        root.addWidget(form)

        self.btn_toggle = QPushButton("Нет аккаунта? Зарегистрироваться")
        self.btn_toggle.setStyleSheet(f"background: transparent; border: none; color: {TEXT_MUTED}; font-size: 12px; text-align: left;")
        self.btn_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_toggle.clicked.connect(self._toggle_mode)
        root.addWidget(self.btn_toggle)

        self.btn_action = QPushButton("Войти")
        self.btn_action.setFixedHeight(40)
        self.btn_action.setStyleSheet(f"background: {ACCENT}; border: none; color: #fff; font-weight: 700; border-radius: 8px; font-size: 14px;")
        self.btn_action.clicked.connect(self._action)
        root.addWidget(self.btn_action)

        root.addStretch()

        self.error_lbl = QLabel("")
        self.error_lbl.setStyleSheet("color: #ed4245; font-size: 11px; background: transparent;")
        self.error_lbl.hide()
        root.addWidget(self.error_lbl)

    def _toggle_mode(self):
        self.mode_login = not self.mode_login
        self.in_display.setVisible(not self.mode_login)
        if self.mode_login:
            self.btn_action.setText("Войти")
            self.btn_toggle.setText("Нет аккаунта? Зарегистрироваться")
            self.setWindowTitle("spiritus \u2014 \u0412\u0445\u043e\u0434")
        else:
            self.btn_action.setText("Зарегистрироваться")
            self.btn_toggle.setText("Уже есть аккаунт? Войти")
            self.setWindowTitle("spiritus \u2014 \u0420\u0435\u0433\u0438\u0441\u0442\u0440\u0430\u0446\u0438\u044f")
        self.error_lbl.hide()

    def _action(self):
        user = self.in_user.text().strip()
        pwd = self.in_pass.text().strip()
        api = self.in_api.text().strip() or "http://localhost:8080"
        notif = self.in_notif.text().strip() or "http://localhost:8081"
        if not user or not pwd:
            self._show_error("Заполните все поля")
            return
        self.error_lbl.hide()
        if self.mode_login:
            self.login_requested.emit(user, pwd, api, notif)
        else:
            disp = self.in_display.text().strip() or user
            self.register_requested.emit(user, disp, pwd, api, notif)

    def _show_error(self, text: str):
        self.error_lbl.setText(text)
        self.error_lbl.show()

    def set_authenticating(self, busy: bool):
        self.btn_action.setEnabled(not busy)
        self.btn_action.setText("Подождите..." if busy else ("Войти" if self.mode_login else "Зарегистрироваться"))
