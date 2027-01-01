#!/usr/bin/env python3
"""Черновики патчноутов (#732): вызывается из automerge.sh.

  release_notes.py draft "<заголовок PR>" [--version X.Y.Z]

Заголовок PR без префикса conventional commit и без номеров issue дописывается пунктом в
release-notes/next.md. С --version (поднята версия Android) next.md собирается в
spiritus-app/src/main/resources/release-notes/<версия>.md, а next.md очищается.
Текст заметок правит владелец вручную.
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
NEXT = os.path.join(ROOT, "release-notes", "next.md")
CATALOG = os.path.join(ROOT, "spiritus-app", "src", "main", "resources", "release-notes")


def clean_title(title):
    t = re.sub(r"^\w+(\([^)]*\))?!?:\s*", "", title.strip())   # feat(scope): …
    t = re.sub(r"\s*\(?#\d+\)?", "", t)                          # номера issue
    t = re.sub(r"\s+", " ", t).strip(" .,;:-")
    return t


def append_draft(title, path=NEXT):
    """Дописывает пункт; дубликат не добавляется. Возвращает True, если файл изменился."""
    t = clean_title(title)
    if not t:
        return False
    line = "• " + t[0].upper() + t[1:]
    old = open(path, encoding="utf-8").read() if os.path.exists(path) else ""
    if line in old.splitlines():
        return False
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(old + ("" if not old or old.endswith("\n") else "\n") + line + "\n")
    return True


def promote(version, path=NEXT, catalog=CATALOG):
    """next.md → <catalog>/<version>.md, next.md очищается. Существующий файл не перезаписывается."""
    if not os.path.exists(path):
        return False
    text = open(path, encoding="utf-8").read()
    dst = os.path.join(catalog, version + ".md")
    if not text.strip() or os.path.exists(dst):
        return False
    os.makedirs(catalog, exist_ok=True)
    with open(dst, "w", encoding="utf-8") as f:
        f.write(text)
    open(path, "w", encoding="utf-8").close()
    return True


def main(argv):
    if len(argv) < 3 or argv[1] != "draft":
        print(__doc__)
        return 2
    append_draft(argv[2])
    if "--version" in argv:
        promote(argv[argv.index("--version") + 1])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
