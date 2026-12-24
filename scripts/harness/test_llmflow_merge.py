#!/usr/bin/env python3
"""Тесты llmflow_merge (#479): python3 -I scripts/harness/test_llmflow_merge.py"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from llmflow_merge import Conflict, merge  # noqa: E402

fails = 0


def check(name, got, want):
    global fails
    ok = got == want
    fails += not ok
    print(("✔ " if ok else "✘ ") + name + ("" if ok else f": получили {got!r}, ждали {want!r}"))


def conflict(name, b, o, t):
    global fails
    try:
        merge(b, o, t)
        fails += 1
        print(f"✘ {name}: ждали конфликт")
    except Conflict:
        print(f"✔ {name}")


# версии: обе стороны подняли с 184 → 186, даже если числа совпали
check("версии суммируются", merge({"v": 184}, {"v": 185}, {"v": 185}), {"v": 186})
check("версия одной стороны", merge({"v": 3}, {"v": 4}, {"v": 3}), {"v": 4})
# одинаковые контейнеры, изменённые обеими, — разбор глубже
check("одинаковые элементы манифеста", merge({"e": {"x": 1}}, {"e": {"x": 2}}, {"e": {"x": 2}}), {"e": {"x": 3}})
# notes: обе дописали
check("дописки notes", merge({"n": "A"}, {"n": "A B"}, {"n": "A C"}), {"n": "A C B"})
# списки по id: новые с обеих сторон, порядок база → их → наши
b = [{"id": "c1", "t": 1}]
check("changelog по id", merge(b, b + [{"id": "c_ours"}], b + [{"id": "c_theirs"}]),
      [{"id": "c1", "t": 1}, {"id": "c_theirs"}, {"id": "c_ours"}])
# дубли id не теряются
d = [{"id": "x", "t": "a"}, {"id": "x", "t": "b"}]
check("дубли id сохраняются", merge(d, d + [{"id": "y"}], d), d + [{"id": "y"}])
# удаление одной стороной
check("удаление ключа", merge({"a": 1, "b": 2}, {"a": 1}, {"a": 1, "b": 2, "c": 3}), {"a": 1, "c": 3})
# настоящие конфликты
conflict("разные правки строки", {"s": "A"}, {"s": "B"}, {"s": "C"})
conflict("удалён vs изменён", {"a": {"x": 1}}, {}, {"a": {"x": 2}})

print("итог:", "OK" if not fails else f"{fails} провал(ов)")
sys.exit(1 if fails else 0)
