#!/usr/bin/env python3
"""Черновики патчноутов (#732): вызывается из automerge.sh.

  release_notes.py draft "<заголовок PR>" [--version X.Y.Z]
  release_notes.py reclaim <файл-черновик-версии>...

Заголовок PR без префикса conventional commit и без номеров issue дописывается пунктом в
release-notes/next.md. С --version (поднята версия Android) next.md собирается в черновик
release-notes/<версия>.md (вне classpath; в каталог приложения
spiritus-app/src/main/resources/release-notes/ его переносит владелец после правки текста),
а next.md очищается. reclaim возвращает пункты черновиков версий, добавленных веткой, в next.md
(повторная попытка automerge после того, как версия успела измениться).
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DRAFTS = os.path.join(ROOT, "release-notes")
NEXT = os.path.join(DRAFTS, "next.md")


def clean_title(title):
    t = re.sub(r"^\w+(\([^)]*\))?!?:\s*", "", title.strip())      # feat(scope): …
    t = re.sub(r"\s*(?:(?:,|(?<!\w)и(?!\w)|&)\s*)?\(?#\d+\)?", "", t)           # номера issue
    t = re.sub(r"\s+", " ", t).strip(" .,;:-")
    return t


def _lines(path):
    return open(path, encoding="utf-8").read().splitlines() if os.path.exists(path) else []


def _add_line(line, path):
    if line in _lines(path):
        return False
    old = open(path, encoding="utf-8").read() if os.path.exists(path) else ""
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(old + ("" if not old or old.endswith("\n") else "\n") + line + "\n")
    return True


def append_draft(title, path=NEXT):
    """Дописывает пункт; дубликат не добавляется. Возвращает True, если файл изменился."""
    t = clean_title(title)
    if not t:
        return False
    return _add_line("• " + t[0].upper() + t[1:], path)


def promote(version, path=NEXT, drafts=DRAFTS):
    """next.md → <drafts>/<version>.md, next.md очищается. Существующий файл не перезаписывается."""
    if not os.path.exists(path):
        return False
    text = open(path, encoding="utf-8").read()
    dst = os.path.join(drafts, version + ".md")
    if not text.strip() or os.path.exists(dst):
        return False
    os.makedirs(drafts, exist_ok=True)
    with open(dst, "w", encoding="utf-8") as f:
        f.write(text)
    open(path, "w", encoding="utf-8").close()
    return True


def reclaim(files, path=NEXT):
    """Пункты черновиков версий возвращаются в next.md, сами файлы удаляются."""
    for f in files:
        if not os.path.isfile(f) or os.path.abspath(f) == os.path.abspath(path):
            continue
        for line in _lines(f):
            if line.strip():
                _add_line(line, path)
        os.remove(f)


def main(argv):
    if len(argv) >= 2 and argv[1] == "reclaim":
        reclaim(argv[2:])
        return 0
    if len(argv) < 3 or argv[1] != "draft":
        print(__doc__)
        return 2
    append_draft(argv[2])
    if "--version" in argv:
        promote(argv[argv.index("--version") + 1])
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
