#!/usr/bin/env python3
"""Статус дочерних сессий run-issues.sh (#718). Использовать через `bash scripts/harness/status.sh [N]`.

Читает .harness/logs/run-<N>.<попытка>.jsonl (stream-json): последний шаг, расход (событие result).
"""
import glob
import json
import os
import re
import subprocess
import sys
import time

LOGRE = re.compile(r"run-(\d+)\.(\d+)\.jsonl$")


def parse_jsonl(path):
    """Возвращает список событий (битые/недописанные строки пропускаются)."""
    events = []
    try:
        with open(path, encoding="utf-8", errors="replace") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    events.append(json.loads(line))
                except ValueError:
                    pass
    except OSError:
        pass
    return events


def _short(s, n=80):
    s = " ".join(str(s).split())
    return s if len(s) <= n else s[: n - 1] + "…"


def _tool_desc(block):
    inp = block.get("input") or {}
    arg = inp.get("command") or inp.get("file_path") or inp.get("description") or inp.get("prompt") \
        or inp.get("pattern") or inp.get("skill") or ""
    return _short(f"{block.get('name', '?')}: {arg}" if arg else block.get("name", "?"))


def steps(events):
    """Шаги ассистента: tool_use и текст, по порядку."""
    out = []
    for ev in events:
        if ev.get("type") != "assistant":
            continue
        for b in (ev.get("message") or {}).get("content") or []:
            if b.get("type") == "tool_use":
                out.append(_tool_desc(b))
            elif b.get("type") == "text" and b.get("text", "").strip():
                out.append(_short(b["text"]))
    return out


def cost(events):
    """Расход попытки: total_cost_usd из result; пока его нет — 0."""
    for ev in reversed(events):
        if ev.get("type") == "result":
            return float(ev.get("total_cost_usd") or 0)
    return 0.0


def attempts(logdir, issue=None):
    """{issue: [(попытка, путь), …]}"""
    res = {}
    for p in glob.glob(os.path.join(logdir, "run-*.jsonl")):
        m = LOGRE.search(p)
        if m and (issue is None or int(m.group(1)) == issue):
            res.setdefault(int(m.group(1)), []).append((int(m.group(2)), p))
    for v in res.values():
        v.sort()
    return res


def is_running(path, now=None):
    """Процесс жив — по свежести файла (run-issues пишет события по ходу) и отсутствию result."""
    if any(e.get("type") == "result" for e in parse_jsonl(path)):
        return False
    return (now or time.time()) - os.path.getmtime(path) < 300


def gh_json(args):
    try:
        r = subprocess.run(["gh"] + args, capture_output=True, text=True, timeout=20)
        return json.loads(r.stdout) if r.returncode == 0 and r.stdout.strip() else None
    except (OSError, ValueError, subprocess.TimeoutExpired):
        return None


def branch_info(issue, root="."):
    """(коммитов в ветке относительно origin/master, PR-строка)"""
    commits, pr = "-", "-"
    wt = os.path.join(root, ".claude", "worktrees", f"{issue}-task")
    if os.path.isdir(wt):
        r = subprocess.run(["git", "-C", wt, "rev-list", "--count", "origin/master..HEAD"],
                           capture_output=True, text=True)
        if r.returncode == 0:
            commits = r.stdout.strip()
        b = subprocess.run(["git", "-C", wt, "rev-parse", "--abbrev-ref", "HEAD"], capture_output=True, text=True)
        br = b.stdout.strip()
        if br and br != "HEAD":
            prs = gh_json(["pr", "list", "--state", "all", "--head", br, "--json", "number,state", "--limit", "1"])
            if prs:
                pr = f"#{prs[0]['number']} {prs[0]['state']}"
    return commits, pr


RECENT_SEC = 3 * 86400  # «недавние» задачи — лог менялся за последние 3 суток


def table(logdir, with_gh=True, root=".", now=None):
    rows = [("issue", "поп.", "жив*", "последний шаг", "коммитов", "PR", "$поп.", "$всего")]
    day = 0.0
    today = time.strftime("%Y-%m-%d")
    for issue, lst in sorted(attempts(logdir).items()):
        num, path = lst[-1]
        if (now or time.time()) - os.path.getmtime(path) > RECENT_SEC:
            continue
        ev = parse_jsonl(path)
        total = sum(cost(parse_jsonl(p)) for _, p in lst)
        for _, p in lst:
            if time.strftime("%Y-%m-%d", time.localtime(os.path.getmtime(p))) == today:
                day += cost(parse_jsonl(p))
        st = steps(ev)
        commits, pr = branch_info(issue, root) if with_gh else ("-", "-")
        rows.append((f"#{issue}", str(num), "да" if is_running(path) else "нет", st[-1] if st else "-",
                     commits, pr, f"{cost(ev):.2f}", f"{total:.2f}"))
    w = [max(len(r[i]) for r in rows) for i in range(len(rows[0]))]
    lines = ["  ".join(c.ljust(w[i]) for i, c in enumerate(r)).rstrip() for r in rows]
    lines.append(f"Итого за день: ${day:.2f}   (* жив = лог менялся < 5 мин назад и нет result)")
    return "\n".join(lines)


def last_steps(logdir, issue, n=15):
    lst = attempts(logdir, issue).get(issue)
    if not lst:
        return f"нет логов для #{issue}"
    st = steps(parse_jsonl(lst[-1][1]))[-n:]
    return "\n".join(st) if st else "шагов пока нет"


def main(argv):
    root = subprocess.run(["git", "rev-parse", "--show-toplevel"], capture_output=True, text=True).stdout.strip() or "."
    # логи лежат в корне основного репозитория (общий для всех worktree)
    common = subprocess.run(["git", "rev-parse", "--git-common-dir"], capture_output=True, text=True).stdout.strip()
    if common:
        root = os.path.dirname(os.path.abspath(common))
    logdir = os.path.join(root, ".harness", "logs")
    if len(argv) > 1 and argv[1].isdigit():
        print(last_steps(logdir, int(argv[1])))
    else:
        print(table(logdir, root=root))


if __name__ == "__main__":
    main(sys.argv)
