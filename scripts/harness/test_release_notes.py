#!/usr/bin/env python3
"""Тесты черновиков патчноутов (#732): python3 -I scripts/harness/test_release_notes.py"""
import os
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import release_notes as rn  # noqa: E402

fails = 0


def check(name, got, want):
    global fails
    ok = got == want
    fails += not ok
    print(("✔ " if ok else "✘ ") + name + ("" if ok else f": получили {got!r}, ждали {want!r}"))


check("префикс и номер убраны", rn.clean_title("feat(spiritus-android): поиск по чату (#12)"), "поиск по чату")
check("fix без скоупа, Closes", rn.clean_title("fix: крэш при повороте #5 и #6"), "крэш при повороте")
check("без префикса", rn.clean_title("Новые стикеры"), "Новые стикеры")

with tempfile.TemporaryDirectory() as d:
    nxt = os.path.join(d, "release-notes", "next.md")
    cat = os.path.join(d, "catalog")
    check("первый пункт", rn.append_draft("feat(a): поиск (#1)", nxt), True)
    check("дубль не добавляется", rn.append_draft("feat(a): поиск (#1)", nxt), False)
    check("второй пункт", rn.append_draft("fix: звонки (#2)", nxt), True)
    check("содержимое", open(nxt, encoding="utf-8").read(), "• Поиск\n• Звонки\n")
    check("сборка в версию", rn.promote("1.2.3", nxt, cat), True)
    check("файл версии", open(os.path.join(cat, "1.2.3.md"), encoding="utf-8").read(), "• Поиск\n• Звонки\n")
    check("next.md очищен", open(nxt, encoding="utf-8").read(), "")
    check("пустой next.md не собирается", rn.promote("1.2.4", nxt, cat), False)
    rn.append_draft("feat: ещё", nxt)
    check("существующая версия не затирается", rn.promote("1.2.3", nxt, cat), False)
    rn.reclaim([os.path.join(cat, "1.2.3.md")], nxt)
    check("reclaim вернул пункты в next.md", open(nxt, encoding="utf-8").read(), "• Ещё\n• Поиск\n• Звонки\n")
    check("reclaim удалил файл версии", os.path.exists(os.path.join(cat, "1.2.3.md")), False)

sys.exit(1 if fails else 0)
