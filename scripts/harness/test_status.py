#!/usr/bin/env python3
"""Тесты разбора stream-json логов (#718): python3 -I scripts/harness/test_status.py"""
import os
import shutil
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import status  # noqa: E402

fails = 0


def check(name, got, want):
    global fails
    ok = got == want
    fails += not ok
    print(("✔ " if ok else "✘ ") + name + ("" if ok else f": получили {got!r}, ждали {want!r}"))


fx = os.path.join(HERE, "fixtures", "run-718.1.jsonl")
ev = status.parse_jsonl(fx)
check("битая последняя строка пропущена", len(ev), 7)
st = status.steps(ev)
check("шаги: текст и tool_use", st, ["Читаю issue и план задачи", "Bash: gh issue view 718 --json title,body",
                                      "Edit: scripts/harness/status.py", "Жду android-dev"])
check("расход из result", status.cost(ev), 1.25)
check("расход без result", status.cost(ev[:3]), 0.0)
check("шаг ≤ 80 символов", len(status._short("x" * 200)), 80)

d = tempfile.mkdtemp()
try:
    shutil.copy(fx, os.path.join(d, "run-718.1.jsonl"))
    p2 = os.path.join(d, "run-718.2.jsonl")
    with open(p2, "w") as f:
        f.write('{"type":"assistant","message":{"content":[{"type":"text","text":"вторая попытка"}]}}\n')
    a = status.attempts(d)
    check("попытки пронумерованы", [n for n, _ in a[718]], [1, 2])
    check("завершённая попытка не жива", status.is_running(os.path.join(d, "run-718.1.jsonl")), False)
    check("свежая без result — жива", status.is_running(p2), True)
    check("старая без result — не жива", status.is_running(p2, now=time.time() + 1000), False)
    check("последние шаги — по последней попытке", status.last_steps(d, 718), "вторая попытка")
    tbl = status.table(d, with_gh=False)
    check("в таблице расход и итог дня", "1.25" in tbl and "Итого за день: $1.25" in tbl, True)
finally:
    shutil.rmtree(d)

sys.exit(1 if fails else 0)
