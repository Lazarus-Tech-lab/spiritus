"""spiritus-dis: Discord-style desktop client for the Spiritus messenger API."""

import sys
from PyQt6.QtWidgets import QApplication

from api import ApiClient
from theme import apply
from ui.main_window import MainWindow


def main():
    app = QApplication(sys.argv)
    apply(app)
    api = ApiClient()
    win = MainWindow(api)
    win.show()
    sys.exit(app.exec())


if __name__ == "__main__":
    main()
