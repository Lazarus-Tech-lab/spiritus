#!/usr/bin/env python3
"""Конвейер (#65): issue → worktree → бриф (Claude Sonnet) → код (локальная LLM / opencode)
→ своя проверка → ревью (Claude Sonnet) → до N кругов доработки → push + PR → [мёрж].

Claude тратится только на бриф и ревью; код пишет локальная Qwen4 на Strata (через Unsloth)
или бесплатная облачная модель через opencode. Подробно — scripts/local-llm/README.md.

    python scripts/local-llm/pipeline.py 60
    python scripts/local-llm/pipeline.py 60 --coder opencode:opencode/deepseek-v4.1-flash-free
    python scripts/local-llm/pipeline.py 60 --brief my-brief.md --merge
"""
from __future__ import annotations

import argparse
import datetime as dt
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.request
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
sys.stderr.reconfigure(encoding="utf-8", errors="replace")
HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
HOME = Path.home()
WINDOWS = os.name == "nt"
UNSLOTH = HOME / ".unsloth" / "studio" / "bin" / ("unsloth.exe" if WINDOWS else "unsloth")
STUDIO = "http://127.0.0.1:8888"
# Модель и настройки, проверенные на RTX 4080 SUPER 16 ГБ + 32 ГБ RAM (см. README).
SERVER_ARGS = ["run", "--model", "unsloth/Qwen4-35B-A3B-GGUF", "--gguf-variant", "UD-IQ4_XS",
               "--engine", "strata", "--yes", "--api-only", "--context-length", "131072",
               "--api-key-name", "localqwen"]
SERVER_ENV = {"STRATA_RESIDENT_HEADROOM_GIB": "4", "PYTHONUNBUFFERED": "1"}
DENY_BASH = ["git push", "git checkout", "git switch", "git reset", "git rebase", "git merge",
             "git worktree", "rm -rf", "start", "explorer"]
TRANSLIT = dict(zip("абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
                    ["a", "b", "v", "g", "d", "e", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r",
                     "s", "t", "u", "f", "h", "c", "ch", "sh", "sch", "", "y", "", "e", "yu", "ya"]))


# ───────────────────────────── утилиты ─────────────────────────────

class Log:
    def __init__(self, path: Path):
        self.path = path

    def __call__(self, msg: str):
        line = f"[{dt.datetime.now():%H:%M:%S}] {msg}"
        print(line, flush=True)
        with self.path.open("a", encoding="utf-8") as f:
            f.write(line + "\n")


def run(cmd, cwd=None, env=None, timeout=None, check=False, stdin=None) -> subprocess.CompletedProcess:
    """Команда с захватом вывода (UTF-8). На таймауте убивает всё дерево процессов."""
    full_env = {**os.environ, **(env or {})}
    p = subprocess.Popen(cmd, cwd=cwd, env=full_env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                         stdin=subprocess.PIPE if stdin is not None else subprocess.DEVNULL,
                         text=True, encoding="utf-8", errors="replace")
    try:
        out, _ = p.communicate(stdin, timeout=timeout)
    except subprocess.TimeoutExpired:
        kill_tree(p.pid)
        out, _ = p.communicate()
        out = (out or "") + f"\n[pipeline] TIMEOUT {timeout} s — процесс остановлен"
        return subprocess.CompletedProcess(cmd, 124, out, None)
    if check and p.returncode != 0:
        raise SystemExit(f"Команда упала ({p.returncode}): {cmd}\n{out[-3000:]}")
    return subprocess.CompletedProcess(cmd, p.returncode, out, None)


def kill_tree(pid: int):
    if WINDOWS:
        subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"], capture_output=True)
    else:
        subprocess.run(["pkill", "-TERM", "-P", str(pid)], capture_output=True)
        subprocess.run(["kill", "-9", str(pid)], capture_output=True)


def git(*args, cwd=REPO, check=True) -> str:
    return run(["git", *args], cwd=cwd, check=check).stdout.strip()


def tail(text: str, n: int = 40) -> str:
    return "\n".join((text or "").strip().splitlines()[-n:])


def slugify(title: str) -> str:
    t = re.sub(r"^\[[^\]]*\]\s*", "", title).lower()
    t = "".join(TRANSLIT.get(c, c) for c in t)
    t = re.sub(r"[^a-z0-9]+", "-", t).strip("-")
    return "-".join(t.split("-")[:4]) or "task"


def claude_json(prompt: str, cwd: Path, model: str, tools: str, timeout: int, extra_dirs=()) -> dict:
    """Один вызов Claude Code в режиме --print (тратит лимиты Claude). Возвращает result/cost/usage."""
    cmd = [shutil.which("claude") or "claude", "--print", "--model", model, "--output-format", "json", "--strict-mcp-config",
           "--allowedTools", tools, "--disallowedTools", "Edit Write NotebookEdit WebFetch WebSearch"]
    for d in extra_dirs:
        cmd += ["--add-dir", str(d)]
    r = run(cmd, cwd=cwd, timeout=timeout, stdin=prompt)
    try:
        d = json.loads(r.stdout.strip().splitlines()[-1])
    except (json.JSONDecodeError, IndexError):
        return {"result": r.stdout, "cost": 0.0, "error": True, "usage": {}}
    return {"result": d.get("result") or "", "cost": float(d.get("total_cost_usd") or 0.0),
            "usage": d.get("usage") or {}, "error": bool(d.get("is_error"))}


def last_json_object(text: str) -> dict | None:
    text = re.sub(r"```(?:json)?", "", text)
    for m in reversed(list(re.finditer(r"\{", text))):
        try:
            obj, _ = json.JSONDecoder().raw_decode(text[m.start():])
            if isinstance(obj, dict) and "verdict" in obj:
                return obj
        except json.JSONDecodeError:
            continue
    return None


# ───────────────────────────── сервер Strata ─────────────────────────────

def studio_up() -> bool:
    try:
        with urllib.request.urlopen(STUDIO + "/api/health", timeout=3) as r:
            return r.status == 200
    except OSError:
        return False


def start_server(log: Log, run_dir: Path) -> subprocess.Popen | None:
    """Поднять Unsloth + Strata, если не поднят. Возвращает процесс, если запускали сами."""
    if studio_up():
        # Поднят вручную (или другим прогоном): считаем, что модель загружена, и не гасим в конце.
        log("Unsloth уже запущен — использую его как есть и не останавливаю в конце")
        return None
    # Gradle/Kotlin-демоны съедают RAM, нужную Strata под эксперты.
    gradlew = REPO / "spiritus-android" / ("gradlew.bat" if WINDOWS else "gradlew")
    run([str(gradlew), "--stop"], cwd=gradlew.parent, timeout=120)
    out = (run_dir / "server.log").open("w", encoding="utf-8")
    log("Запускаю Unsloth + Strata (Qwen4-35B-A3B UD-IQ4_XS, 128k, headroom 4 ГБ)…")
    proc = subprocess.Popen([str(UNSLOTH), *SERVER_ARGS], cwd=HOME, env={**os.environ, **SERVER_ENV},
                            stdout=out, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL)
    deadline = time.time() + 25 * 60
    while time.time() < deadline:
        time.sleep(10)
        text = (run_dir / "server.log").read_text(encoding="utf-8", errors="replace")
        if "Anthropic Messages:" in text:
            log("Strata готова")
            return proc
        if proc.poll() is not None or "Error:" in text:
            raise SystemExit("Strata не запустилась:\n" + tail(text, 25))
    kill_tree(proc.pid)
    raise SystemExit("Strata не поднялась за 25 минут — см. server.log")


def stop_server(proc, log: Log):
    if proc is None:
        return
    run([str(UNSLOTH), "studio", "stop"], timeout=120)
    log("Unsloth/Strata остановлен")


# ───────────────────────────── кодер ─────────────────────────────

def coder_prompt(run_dir: Path, task_file: str, wt: Path) -> str:
    return (f"Сначала прочитай два файла: {run_dir / 'common.md'} (общие правила) и {run_dir / task_file} "
            f"(задание). Абсолютный путь к worktree: {wt}. Затем выполни задание полностью: изучи код "
            f"(только указанные места, кусками), внеси правки, запусти проверку, закоммить. В конце — краткий отчёт.")


def run_coder(kind: str, run_dir: Path, wt: Path, task_file: str, tag: str, timeout: int, log: Log) -> dict:
    prompt = coder_prompt(run_dir, task_file, wt)
    out_path = run_dir / f"coder-{tag}.jsonl"
    t0 = time.time()
    if kind == "local":
        cmd = [str(UNSLOTH), "start", "claude", "--print", prompt,
               "--output-format", "stream-json", "--verbose", "--strict-mcp-config",
               "--add-dir", str(run_dir), "--permission-mode", "acceptEdits",
               "--allowedTools", "Read Edit Write Glob Grep TodoWrite Bash",
               "--disallowedTools", " ".join(f"Bash({p}:*)" for p in DENY_BASH) + " WebFetch WebSearch",
               "--max-turns", "200"]
        env = {}
    else:  # opencode:<provider/model>
        model = kind.split(":", 1)[1]
        cfg = run_dir / "opencode.json"
        cfg.write_text(json.dumps({"$schema": "https://opencode.ai/config.json", "permission": {
            "bash": {f"{p}*": "deny" for p in DENY_BASH}, "webfetch": "deny"}}, ensure_ascii=False, indent=2), encoding="utf-8")
        cmd = ["opencode", "run", "-m", model, "--dir", str(wt), "--format", "json", "--auto", prompt]
        env = {"OPENCODE_CONFIG": str(cfg)}
        if WINDOWS:
            cmd[0] = shutil.which("opencode") or "opencode.cmd"
    log(f"Кодер ({kind}) — {tag}…")
    r = run(cmd, cwd=wt, env=env, timeout=timeout)
    out_path.write_text(r.stdout, encoding="utf-8")
    stats = {"tag": tag, "coder": kind, "seconds": round(time.time() - t0), "exit": r.returncode}
    stats.update(coder_usage(r.stdout))
    log(f"Кодер завершил: {stats}")
    return stats


def coder_usage(stream: str) -> dict:
    """Токены из stream-json Claude Code (последнее событие result) или из событий opencode."""
    inp = out = cache = 0
    turns = 0
    report = ""
    for line in stream.splitlines():
        try:
            d = json.loads(line)
        except json.JSONDecodeError:
            continue
        if d.get("type") == "result":
            u = d.get("usage") or {}
            inp, out, cache = u.get("input_tokens", 0), u.get("output_tokens", 0), u.get("cache_read_input_tokens", 0)
            turns = d.get("num_turns", 0)
            report = d.get("result") or ""
        tok = (d.get("part") or {}).get("tokens") if isinstance(d.get("part"), dict) else None
        if tok:  # opencode: step-finish {tokens: {input, output, cache: {read}}}
            inp += tok.get("input", 0)
            out += tok.get("output", 0)
            cache += (tok.get("cache") or {}).get("read", 0)
            turns += 1
        if d.get("type") == "text" and isinstance(d.get("part"), dict):
            report = d["part"].get("text") or report
    return {"input_tokens": inp, "output_tokens": out, "cache_read_tokens": cache, "turns": turns,
            "report": report[-4000:]}


# ───────────────────────────── своя проверка ─────────────────────────────

def docker_ok() -> bool:
    return run(["docker", "info"], timeout=30).returncode == 0


def verify(wt: Path, issue: int, log: Log) -> tuple[bool, str]:
    """Сборка и тесты по затронутым модулям. Docker Desktop не запускаем: без него бэкенд проверит CI."""
    notes, ok = [], True
    dirty = git("status", "--porcelain", cwd=wt, check=False)
    if dirty:
        ok = False
        notes.append("Есть незакоммиченные изменения:\n" + dirty)
    changed = git("diff", "--name-only", "origin/master...HEAD", cwd=wt, check=False).splitlines()
    if not changed:
        return False, "Коммитов в ветке нет — кодер ничего не сделал."
    notes.append("Изменённые файлы:\n" + "\n".join(changed))
    if any(f.startswith("spiritus-android/") for f in changed):
        log("Проверка: Android testDebugUnitTest assembleDebug…")
        gw = wt / "spiritus-android" / ("gradlew.bat" if WINDOWS else "gradlew")
        r = run([str(gw), "--no-daemon", "-q", "-Dkotlin.compiler.execution.strategy=in-process",
                 "-Dorg.gradle.jvmargs=-Xmx2g", "testDebugUnitTest", "assembleDebug"], cwd=gw.parent, timeout=1800)
        good = r.returncode == 0
        ok &= good
        errs = "\n".join(l for l in r.stdout.splitlines() if re.match(r"^(e:|FAILURE|> Task .*FAILED|.*Test.*FAILED)", l))
        notes.append("Android: OK" if good else "Android: FAILED\n" + (errs or tail(r.stdout, 15)))
    backend = [f for f in changed if f.startswith(("spiritus-app/", "spiritus-notification/", "spiritus-media/", "pom.xml"))]
    if backend:
        if not docker_ok():
            notes.append("Бэкенд: Docker не запущен — проверка пропущена, её сделает CI.")
        else:
            tests = sorted({Path(f).stem for f in backend if "/src/test/" in f and f.endswith("Test.java")})
            goal = (["test", "-Dtest=" + ",".join(tests), "-Dsurefire.failIfNoSpecifiedTests=false"]
                    if tests else ["test-compile"])
            log(f"Проверка: бэкенд в Docker ({' '.join(goal)})…")
            src = str(wt).replace("\\", "/")
            r = run(["docker", "run", "--rm", "-v", f"{src}:/src", "-v", "spiritus-m2:/root/.m2", "-w", "/src",
                     "maven:3.9-eclipse-temurin-21", "bash", "-c",
                     "apt-get update -qq >/dev/null && apt-get install -y -qq ffmpeg >/dev/null 2>&1; "
                     f"mvn -B -q {' '.join(goal)}"], timeout=1800, env={"MSYS_NO_PATHCONV": "1"})
            good = r.returncode == 0
            ok &= good
            lines = [l for l in r.stdout.splitlines() if re.search(r"Tests run:|FAIL|expected|ERROR\]|\.java:\[", l)]
            notes.append(f"Бэкенд ({' '.join(goal)}): {'OK' if good else 'FAILED'}\n" + "\n".join(lines[:40]))
    return ok, "\n\n".join(n for n in notes if n)


# ───────────────────────────── главное ─────────────────────────────

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("issue", type=int)
    ap.add_argument("--coder", default="local", help="local | opencode:<provider/model>")
    ap.add_argument("--brief", help="готовый бриф (Markdown) вместо генерации Sonnet")
    ap.add_argument("--brief-model", default="sonnet")
    ap.add_argument("--review-model", default="sonnet")
    ap.add_argument("--review", choices=["claude", "manual"], default="claude",
                    help="manual: после зелёной проверки остановиться (код 3) — ревью делает надзиратель")
    ap.add_argument("--publish", metavar="VERDICT_JSON",
                    help="только push + PR из готового worktree по вердикту ревью (после --review manual)")
    ap.add_argument("--rounds", type=int, default=2, help="кругов доработки после ревью/проверки")
    ap.add_argument("--coder-timeout", type=int, default=60, help="минут на один прогон кодера")
    ap.add_argument("--merge", action="store_true", help="после зелёного CI смёржить PR (squash)")
    ap.add_argument("--keep-server", action="store_true", help="не гасить Strata в конце")
    ap.add_argument("--wt-root", default=str(HOME / ".spiritus-llm"), help="где держать worktree и отчёты")
    a = ap.parse_args()

    root = Path(a.wt_root)
    stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    run_dir = root / "runs" / f"{a.issue}-{stamp}"
    run_dir.mkdir(parents=True, exist_ok=True)
    log = Log(run_dir / "pipeline.log")
    report = {"issue": a.issue, "coder": a.coder, "started": stamp, "steps": [], "claude_usd": 0.0}

    def save():
        (run_dir / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

    # 1. Задача и ветка
    iss = json.loads(run([shutil.which("gh") or "gh", "issue", "view", str(a.issue), "--json", "title,body,labels,comments"],
                         cwd=REPO, check=True).stdout)
    title = iss["title"]
    issue_text = f"{title}\n\n{iss.get('body') or ''}" + "".join(
        f"\n\nКомментарий: {c['body']}" for c in iss.get("comments") or [])
    is_bug = any(l["name"] == "bug" for l in iss.get("labels") or [])
    branch = f"{'fix' if is_bug else 'feature'}/{a.issue}-{slugify(title)}"
    wt = root / f"wt-{a.issue}"
    log(f"#{a.issue} «{title}» → {branch}, worktree {wt}, отчёт {run_dir}")
    git("fetch", "-q", "origin")
    if wt.exists():
        log("worktree уже есть — продолжаю в нём")
    else:
        exists = run(["git", "rev-parse", "--verify", "-q", branch], cwd=REPO).returncode == 0
        git("worktree", "add", "-q", *([str(wt), branch] if exists else ["-b", branch, str(wt), "origin/master"]))
    report.update(branch=branch, worktree=str(wt))

    backend_rule = ("Docker запущен. Гоняй ТОЛЬКО затронутый тест-класс, вывод фильтруй:\n"
                    f"    `MSYS_NO_PATHCONV=1 docker run --rm -v \"{str(wt).replace(chr(92), '/')}:/src\" -v spiritus-m2:/root/.m2 "
                    "-w /src maven:3.9-eclipse-temurin-21 bash -c \"apt-get update -qq >/dev/null && apt-get install -y -qq "
                    "ffmpeg >/dev/null 2>&1; mvn -B -pl spiritus-app test -Dtest=ИмяТестКласса 2>&1 | grep -E "
                    "'Tests run:|FAIL|expected|ERROR\\]|\\.java:\\[' | head -40\"`\n"
                    "    Не больше 3 прогонов; полный набор прогонит CI."
                    if docker_ok() else
                    "Docker не запущен и запускать его нельзя: бэкенд-тесты не гоняй, проверь только, что код "
                    "очевидно компилируется (импорты, сигнатуры); тесты напиши — их прогонит конвейер/CI.")
    common = (HERE / "common.md").read_text(encoding="utf-8")
    for k, v in {"{WT}": str(wt), "{BRANCH}": branch, "{ISSUE}": str(a.issue),
                 "{DATE}": dt.date.today().isoformat(), "{BACKEND_RULE}": backend_rule}.items():
        common = common.replace(k, v)
    (run_dir / "common.md").write_text(common, encoding="utf-8")

    if a.publish:
        verdict = json.loads(Path(a.publish).read_text(encoding="utf-8"))
        report["steps"].append({"step": "review", "model": "manual", "verdict": verdict})
        return publish(a, report, verdict, branch, wt, run_dir, log, save)

    # 2. Бриф
    if a.brief:
        brief = Path(a.brief).read_text(encoding="utf-8")
        log("Бриф взят из файла")
    else:
        log(f"Бриф: Claude {a.brief_model} исследует код…")
        p = (HERE / "brief-prompt.md").read_text(encoding="utf-8")
        p = p.replace("{ISSUE}", str(a.issue)).replace("{ISSUE_TEXT}", issue_text)
        c = claude_json(p, wt, a.brief_model, "Read Grep Glob Bash(git log:*) Bash(git grep:*)", 1800)
        brief = c["result"].strip()
        report["claude_usd"] += c["cost"]
        report["steps"].append({"step": "brief", "model": a.brief_model, "usd": c["cost"], "usage": c["usage"]})
        if c["error"] or len(brief) < 200:
            save()
            raise SystemExit(f"Бриф не получился:\n{brief[:2000]}")
        log(f"Бриф готов ({len(brief)} символов, ${c['cost']:.3f})")
    (run_dir / "task.md").write_text(brief, encoding="utf-8")
    save()

    # 3. Кодер → проверка → ревью, до N кругов доработки
    server = start_server(log, run_dir) if a.coder == "local" else None
    verdict = None
    try:
        task_file = "task.md"
        for rnd in range(a.rounds + 1):
            st = run_coder(a.coder, run_dir, wt, task_file, f"r{rnd}", a.coder_timeout * 60, log)
            report["steps"].append({"step": "coder", **st})
            ok, vtext = verify(wt, a.issue, log)
            (run_dir / f"verify-r{rnd}.txt").write_text(vtext, encoding="utf-8")
            report["steps"].append({"step": "verify", "round": rnd, "ok": ok})
            save()
            if not ok:
                log("Проверка красная")
                if rnd == a.rounds:
                    verdict = {"verdict": "escalate", "summary": "Проверка не прошла после всех кругов",
                               "findings": []}
                    break
                fix = run_dir / f"fix-r{rnd + 1}.md"
                fix.write_text(f"# Доработка задачи #{a.issue}\n\nИсходное задание — {run_dir / 'task.md'}.\n"
                               f"Твои коммиты уже в ветке. Автоматическая проверка НЕ прошла:\n\n```\n{vtext[-6000:]}\n```\n\n"
                               "Исправь, прогони проверку, закоммить.", encoding="utf-8")
                task_file = fix.name
                continue
            if a.review == "manual":
                verdict = {"verdict": "manual"}
                break
            log(f"Ревью: Claude {a.review_model}…")
            p = (HERE / "review-prompt.md").read_text(encoding="utf-8")
            for k, v in {"{BRANCH}": branch, "{ISSUE}": str(a.issue), "{ISSUE_TEXT}": issue_text,
                         "{BRIEF}": brief, "{VERIFY}": vtext[-5000:]}.items():
                p = p.replace(k, v)
            c = claude_json(p, wt, a.review_model,
                            "Read Grep Glob Bash(git diff:*) Bash(git log:*) Bash(git show:*) Bash(git status:*)", 1800)
            report["claude_usd"] += c["cost"]
            verdict = last_json_object(c["result"]) or {"verdict": "escalate", "summary": "Ревьюер ответил не JSON",
                                                       "findings": [], "raw": c["result"][:3000]}
            report["steps"].append({"step": "review", "round": rnd, "model": a.review_model, "usd": c["cost"],
                                    "usage": c["usage"], "verdict": verdict})
            (run_dir / f"review-r{rnd}.json").write_text(json.dumps(verdict, ensure_ascii=False, indent=2), encoding="utf-8")
            save()
            log(f"Вердикт: {verdict['verdict']} — {verdict.get('summary', '')} (${c['cost']:.3f})")
            if verdict["verdict"] != "fix" or rnd == a.rounds:
                break
            items = "\n".join(f"{i + 1}. [{f.get('severity')}] {f.get('file')}:{f.get('line')} — {f.get('problem')} "
                              f"→ {f.get('fix')}" for i, f in enumerate(verdict.get("findings") or []))
            fix = run_dir / f"fix-r{rnd + 1}.md"
            fix.write_text(f"# Доработка задачи #{a.issue} по ревью\n\nИсходное задание — {run_dir / 'task.md'}.\n"
                           f"Твои коммиты уже в ветке. Ревьюер нашёл:\n\n{items}\n\n"
                           "Исправь только это, прогони проверку, закоммить.", encoding="utf-8")
            task_file = fix.name
    finally:
        if not a.keep_server:
            stop_server(server, log)

    # 4. PR / эскалация
    if (verdict or {}).get("verdict") == "manual":
        report["final"] = "manual"
        save()
        log(f"Проверка зелёная, жду ревью надзирателя. Промпт ревью — {HERE / 'review-prompt.md'}; затем: "
            f"python {Path(__file__).name} {a.issue} --publish <вердикт.json>")
        sys.exit(3)
    final = (verdict or {}).get("verdict")
    if final == "fix":
        final = "escalate"
    report["final"] = final
    if final != "approve":
        save()
        log(f"Стоп: нужен человек или старшая модель. Ветка {branch}, worktree {wt}, отчёт {run_dir}")
        sys.exit(2)

    publish(a, report, verdict, branch, wt, run_dir, log, save)


def publish(a, report, verdict, branch, wt, run_dir, log, save):
    git("push", "-q", "-u", "origin", branch, cwd=wt)
    coder_steps = [s for s in report["steps"] if s["step"] == "coder"]
    if not coder_steps:  # --publish: шаги кодера — из прошлых прогонов этой задачи
        for prev in sorted(run_dir.parent.glob(f"{a.issue}-*/report.json")):
            old = json.loads(prev.read_text(encoding="utf-8"))
            coder_steps += [s for s in old.get("steps", []) if s["step"] == "coder"]
            report["claude_usd"] += old.get("claude_usd", 0.0)
    reviewer = a.review_model if a.review == "claude" and not a.publish else "надзиратель"
    nits = "\n".join(f"- {f.get('file')}:{f.get('line')} — {f.get('problem')}" for f in verdict.get("findings") or [])
    body = (f"Closes #{a.issue}\n\n{verdict.get('summary', '')}\n\n"
            f"**Отчёт кодера:**\n\n{(coder_steps[-1].get('report', '') if coder_steps else '')[:3000]}\n\n"
            + (f"**Замечания ревью (не блокируют):**\n{nits}\n\n" if nits else "")
            + f"Код: {'локальная Qwen4-35B-A3B на Strata' if a.coder == 'local' else a.coder} "
              f"({len(coder_steps)} прогон(а), {sum(s['seconds'] for s in coder_steps) // 60} мин). "
              f"Бриф/ревью: {'файл' if a.brief else 'Claude ' + a.brief_model}/{reviewer} (Claude в конвейере: ${report['claude_usd']:.2f}). "
              "Конвейер `scripts/local-llm/pipeline.py`. Версии не поднимались.\n\n"
              "🤖 Generated with [Claude Code](https://claude.com/claude-code)")
    msg = git("log", "--reverse", "--format=%s", "origin/master..HEAD", cwd=wt).splitlines()[0]
    pr_title = re.sub(r"\s*\(#\d+\)\s*$", "", msg) + f" (#{a.issue})"
    pr = run([shutil.which("gh") or "gh", "pr", "create", "--base", "master", "--head", branch, "--title", pr_title, "--body-file", "-"],
             cwd=wt, stdin=body, check=True).stdout
    pr = (re.findall(r"https://github\.com/\S+/pull/\d+", pr) or [pr.strip()])[-1]
    report["pr"] = pr
    log(f"PR: {pr}")
    if a.merge:
        log("Жду CI…")
        time.sleep(30)
        ci = run([shutil.which("gh") or "gh", "pr", "checks", pr, "--watch", "--fail-fast"], cwd=wt, timeout=3600)
        if ci.returncode == 0:
            run([shutil.which("gh") or "gh", "pr", "merge", pr, "--squash"], cwd=wt, check=True)
            report["merged"] = True
            log("Смёржено")
        else:
            log("CI красный — PR оставлен открытым")
    save()
    log(f"Готово. Claude: ${report['claude_usd']:.2f}. Отчёт: {run_dir / 'report.json'}")


if __name__ == "__main__":
    main()
