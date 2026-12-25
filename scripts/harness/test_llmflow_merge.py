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
check("версии суммируются", merge({"template_version": 184}, {"template_version": 185}, {"template_version": 185}), {"template_version": 186})
check("версия одной стороны", merge({"expected_version": 3}, {"expected_version": 4}, {"expected_version": 3}), {"expected_version": 4})
check("координата: одинаковый сдвиг не суммируется", merge({"x": 10}, {"x": 20}, {"x": 20}), {"x": 20})
# одинаковые контейнеры, изменённые обеими, — разбор глубже
check("одинаковые элементы манифеста", merge({"e": {"expected_version": 1}}, {"e": {"expected_version": 2}}, {"e": {"expected_version": 2}}), {"e": {"expected_version": 3}})
# notes: обе дописали
check("дописки notes", merge({"notes": "A"}, {"notes": "A B"}, {"notes": "A C"}), {"notes": "A C B"})
# списки по id: новые с обеих сторон, порядок база → их → наши
b = [{"id": "c1", "t": 1}]
check("changelog по id", merge(b, b + [{"id": "c_ours"}], b + [{"id": "c_theirs"}]),
      [{"id": "c1", "t": 1}, {"id": "c_theirs"}, {"id": "c_ours"}])
# дубли id не теряются
d = [{"id": "x", "t": "a"}, {"id": "x", "t": "b"}]
check("дубли id сохраняются", merge(d, d + [{"id": "y"}], d), d + [{"id": "y"}])
# удаление одной стороной
check("удаление ключа", merge({"a": 1, "b": 2}, {"a": 1}, {"a": 1, "b": 2, "c": 3}), {"a": 1, "c": 3})
# #591: две ветки делают note по одному узлу — template_version (llmflow) и expected_version (manifest) совпадают
def _lf(v, cl):
    return {"diagrams": [{"id": "d", "nodes": [{"id": "arch_client", "template_version": v}]}], "changelog": [{"id": c} for c in cl]}


def _mf(v, s):
    return {"intent": {"elements": {"arch_client": {"expected_version": v}}, "project_info": {"spec_version": s}}}


_l = merge(_lf(5, []), _lf(6, ["a"]), _lf(6, ["b"]))
_m = merge(_mf(5, 1), _mf(6, 2), _mf(6, 2))
check("llmflow: узел +2", _l["diagrams"][0]["nodes"][0]["template_version"], 7)
check("manifest: элемент +2", _m["intent"]["elements"]["arch_client"]["expected_version"], 7)
check("manifest: spec_version +2", _m["intent"]["project_info"]["spec_version"], 3)
# одна ветка правит узел, другая — только spec_version/другой узел
check("узел правила одна сторона",
      merge(_mf(5, 1), _mf(6, 2), _mf(5, 2))["intent"]["elements"]["arch_client"]["expected_version"], 6)

# настоящие конфликты
conflict("разные правки строки", {"s": "A"}, {"s": "B"}, {"s": "C"})
conflict("label с общим префиксом — не склеивать", {"label": "Chat"}, {"label": "ChatList"}, {"label": "ChatView"})
conflict("координаты изменены по-разному", {"x": 1}, {"x": 2}, {"x": 3})
conflict("список: удалён vs изменён", [{"id": "a", "v": 1}], [], [{"id": "a", "v": 2}])
conflict("удалён vs изменён", {"a": {"x": 1}}, {}, {"a": {"x": 2}})

print("итог:", "OK" if not fails else f"{fails} провал(ов)")
sys.exit(1 if fails else 0)
