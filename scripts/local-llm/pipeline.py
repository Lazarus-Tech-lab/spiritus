#!/usr/bin/env python3
"""Конвейер (#65): локальная/бесплатная LLM пишет код, свежий агент её проверяет, Claude — финальное ревью в PR.

    python pipeline.py mode [local|cloud|pause]   режим: ПК свободен / работаю (бесплатное облако) / стоп
    python pipeline.py queue [--once]             брать задачи с меткой `llm` по очереди, пока не пауза
    python pipeline.py run 49 [--brief файл]      одна задача
    python pipeline.py status                     режим, очередь, PR конвейера, ждущие финального ревью

Задача: worktree → бриф (комментарий «## Бриф» в issue, файл или сам кодер) → кодер (коммит, без push)
→ сборка/тесты → самопроверка СВЕЖИМ агентом (новая сессия, только чтение) → правка → снова свежий
ревьюер … пока не одобрит / не кончатся круги или время → push + PR (draft, если не одобрено).
Мёрж — только после финального ревью Claude в PR. Подробно — README.md рядом.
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
import threading
import time
import urllib.request
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")
sys.stderr.reconfigure(encoding="utf-8", errors="replace")
HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
HOME = Path.home()
ROOT = Path(os.environ.get("SPIRITUS_LLM_HOME", HOME / ".spiritus-llm"))
WINDOWS = os.name == "nt"
UNSLOTH = HOME / ".unsloth" / "studio" / "bin" / ("unsloth.exe" if WINDOWS else "unsloth")
STUDIO = "http://127.0.0.1:8888"
QUEUE_LABEL = "llm"
PR_MARK = "<!-- llm-pipeline -->"
# Проверено на RTX 4080 SUPER 16 ГБ + 32 ГБ RAM (README): headroom 4 ГБ = 0 чтений SSD при генерации.
SERVER_ARGS = ["run", "--model", "unsloth/Qwen4-35B-A3B-GGUF", "--gguf-variant", "UD-IQ4_XS",
               "--engine", "strata", "--yes", "--api-only", "--context-length", "131072",
               "--api-key-name", "localqwen"]
SERVER_ENV = {"STRATA_RESIDENT_HEADROOM_GIB": "4", "PYTHONUNBUFFERED": "1"}
# Бесплатные модели opencode по приоритету; переопределяются в ~/.spiritus-llm/models.json {"cloud": [...]}.
CLOUD_MODELS = ["opencode/deepseek-v4.1-flash-free", "opencode/mimo-v2.6-flash-free", "opencode/hy4-flash-free",
                "opencode/nemotron-3.5-lightning-free", "opencode/flint-v1.1-free", "opencode/muse-ember-1.1-free"]
IDLE_MIN = 10  # облачная модель молчит дольше — обрываем и берём следующую (внутри шага бывает долгая сборка)
COOLDOWN_MIN = 60  # модель, упёршаяся в лимит/ошибку, пропускается столько минут
LIMIT_RE = re.compile(r"rate.?limit|429|quota|too many requests|insufficient|exceeded|overloaded|503", re.I)
DENY_BASH = ["git push", "git checkout", "git switch", "git reset", "git rebase", "git merge",
             "git worktree", "git branch -D", "rm -rf", "start ", "explorer"]
READ_BASH = ["git diff", "git log", "git show", "git status"]
TRANSLIT = dict(zip("абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
                    ["a", "b", "v", "g", "d", "e", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r",
                     "s", "t", "u", "f", "h", "c", "ch", "sh", "sch", "", "y", "", "e", "yu", "ya"]))


class Silent(subprocess.TimeoutExpired):
    """Процесс жив, но ничего не выводит дольше idle_timeout."""


class Paused(Exception):
    """Пользователь переключил режим на pause — задачу бросаем, worktree остаётся для продолжения."""


# ───────────────────────────── утилиты ─────────────────────────────

class Log:
    def __init__(self, *paths: Path):
        self.paths = paths

    def __call__(self, msg: str):
        line = f"[{dt.datetime.now():%m-%d %H:%M:%S}] {msg}"
        print(line, flush=True)
        for p in self.paths:
            with p.open("a", encoding="utf-8") as f:
                f.write(line + "\n")


def run(cmd, cwd=None, env=None, timeout=None, check=False, stdin=None,
        idle_timeout=None) -> subprocess.CompletedProcess:
    """Команда с захватом вывода (UTF-8). На таймауте (общем или тишины) убивает всё дерево процессов."""
    cmd = [shutil.which(cmd[0]) or cmd[0], *cmd[1:]]
    p = subprocess.Popen(cmd, cwd=cwd, env={**os.environ, **(env or {})}, stdout=subprocess.PIPE,
                         stderr=subprocess.STDOUT, stdin=subprocess.PIPE if stdin is not None else subprocess.DEVNULL,
                         text=True, encoding="utf-8", errors="replace")
    try:
        if idle_timeout:
            out = read_watched(p, timeout, idle_timeout)
        else:
            out, _ = p.communicate(stdin, timeout=timeout)
    except subprocess.TimeoutExpired as e:
        kill_tree(p.pid)
        if idle_timeout:
            p.wait()
            out = e.output
        else:
            out, _ = p.communicate()
        what = "ТИШИНА: нет ни строки вывода" if isinstance(e, Silent) else "ОБЩИЙ ТАЙМАУТ"
        out = (out or "") + f"\n[pipeline] {what} {e.timeout} s — процесс остановлен"
        return subprocess.CompletedProcess(cmd, 124, out, None)
    if check and p.returncode != 0:
        raise RuntimeError(f"Команда упала ({p.returncode}): {' '.join(map(str, cmd))[:300]}\n{out[-3000:]}")
    return subprocess.CompletedProcess(cmd, p.returncode, out, None)


def read_watched(p: subprocess.Popen, timeout, idle_timeout) -> str:
    """Читает вывод построчно; TimeoutExpired, если вышел общий срок или процесс молчит idle_timeout секунд."""
    lines, last = [], [time.monotonic()]

    def pump():
        for line in p.stdout:
            lines.append(line)
            last[0] = time.monotonic()

    t = threading.Thread(target=pump, daemon=True)
    t.start()
    start = time.monotonic()
    while t.is_alive() or p.poll() is None:
        t.join(1) if t.is_alive() else time.sleep(1)
        now = time.monotonic()
        if timeout and now - start > timeout:
            raise subprocess.TimeoutExpired(p.args, timeout, output="".join(lines))
        if idle_timeout and now - last[0] > idle_timeout:
            raise Silent(p.args, idle_timeout, output="".join(lines))
    return "".join(lines)


def kill_tree(pid: int):
    if WINDOWS:
        subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"], capture_output=True)
    else:
        subprocess.run(["pkill", "-TERM", "-P", str(pid)], capture_output=True)
        subprocess.run(["kill", "-9", str(pid)], capture_output=True)


def git(*args, cwd=REPO, check=True) -> str:
    return run(["git", *args], cwd=cwd, check=check).stdout.strip()


def gh_json(*args):
    return json.loads(run(["gh", *args], cwd=REPO, check=True).stdout or "null")


def tail(text: str, n: int = 40) -> str:
    return "\n".join((text or "").strip().splitlines()[-n:])


def slugify(title: str) -> str:
    t = re.sub(r"^\[[^\]]*\]\s*", "", title).lower()
    t = "".join(TRANSLIT.get(c, c) for c in t)
    t = re.sub(r"[^a-z0-9]+", "-", t).strip("-")
    return "-".join(t.split("-")[:4]) or "task"


def load_json(path: Path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        return default


def save_json(path: Path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")


def last_verdict(text: str) -> dict | None:
    text = re.sub(r"```(?:json)?", "", text or "")
    for m in reversed(list(re.finditer(r"\{", text))):
        try:
            obj, _ = json.JSONDecoder().raw_decode(text[m.start():])
            if isinstance(obj, dict) and obj.get("verdict") in ("approve", "fix", "escalate"):
                return obj
        except json.JSONDecodeError:
            continue
    return None


# ───────────────────────────── режим и сервер ─────────────────────────────

MODE_FILE = ROOT / "mode"
SERVER_PID = ROOT / "server.pid"


def get_mode() -> str:
    try:
        m = MODE_FILE.read_text(encoding="utf-8").strip()
    except OSError:
        m = ""
    return m if m in ("local", "cloud", "pause") else "cloud"


def studio_up() -> bool:
    try:
        with urllib.request.urlopen(STUDIO + "/api/health", timeout=3) as r:
            return r.status == 200
    except OSError:
        return False


def stop_server(log=print):
    """Гасим Unsloth, только если его поднимал конвейер (запущенный вручную не трогаем)."""
    if not SERVER_PID.exists():
        return
    if studio_up():
        run([str(UNSLOTH), "studio", "stop"], timeout=120)
    try:
        kill_tree(int(SERVER_PID.read_text()))
    except (ValueError, OSError):
        pass
    SERVER_PID.unlink(missing_ok=True)
    log("Unsloth/Strata остановлен — RAM и VRAM свободны")


def ensure_server(log):
    if studio_up():
        return
    gradlew = REPO / "spiritus-android" / ("gradlew.bat" if WINDOWS else "gradlew")
    run([str(gradlew), "--stop"], cwd=gradlew.parent, timeout=120)  # демоны держат 3–4 ГБ RAM
    slog = ROOT / "server.log"
    log("Запускаю Unsloth + Strata (Qwen4-35B-A3B UD-IQ4_XS, 128k, headroom 4 ГБ)…")
    proc = subprocess.Popen([str(UNSLOTH), *SERVER_ARGS], cwd=HOME, env={**os.environ, **SERVER_ENV},
                            stdout=slog.open("w", encoding="utf-8"), stderr=subprocess.STDOUT,
                            stdin=subprocess.DEVNULL)
    SERVER_PID.write_text(str(proc.pid))
    deadline = time.time() + 25 * 60
    while time.time() < deadline:
        time.sleep(10)
        if get_mode() != "local":
            stop_server(log)
            raise Paused()
        text = slog.read_text(encoding="utf-8", errors="replace")
        if "Anthropic Messages:" in text:
            log("Strata готова")
            return
        if proc.poll() is not None:
            SERVER_PID.unlink(missing_ok=True)
            raise RuntimeError("Strata не запустилась:\n" + tail(text, 25))
    stop_server(log)
    raise RuntimeError("Strata не поднялась за 25 минут — см. server.log")


# ───────────────────────────── модели и агенты ─────────────────────────────

STATS = ROOT / "model-stats.json"


def cloud_models() -> list[str]:
    models = load_json(ROOT / "models.json", {}).get("cloud") or CLOUD_MODELS
    stats = load_json(STATS, {})
    now = time.time()
    return [m for m in models if stats.get(m, {}).get("cooldown_until", 0) < now]


def note_model(model: str, ok: bool):
    stats = load_json(STATS, {})
    s = stats.setdefault(model, {"ok": 0, "fail": 0})
    s["ok" if ok else "fail"] += 1
    if not ok:
        s["cooldown_until"] = time.time() + COOLDOWN_MIN * 60
    save_json(STATS, stats)


OPENCODE_LOG = HOME / ".local" / "share" / "opencode" / "log" / "opencode.log"
_ERR_RE = re.compile(r'error(?:\.error)?="((?:[^"\\]|\\.)*)"')


def opencode_reasons(model: str, since: float) -> str:
    """Почему opencode молчит: ошибки провайдера из его собственного лога (в --format json их не видно)."""
    try:
        with OPENCODE_LOG.open("rb") as f:
            f.seek(0, 2)
            f.seek(max(0, f.tell() - 800_000))
            lines = f.read().decode("utf-8", "replace").splitlines()
    except OSError:
        return ""
    found: dict[str, int] = {}
    for line in lines:
        if "level=ERROR" not in line or (f"modelID={model}" not in line and "models.dev" not in line):
            continue
        m = re.search(r"timestamp=(\S+)", line)
        try:
            ts = dt.datetime.fromisoformat(m.group(1).replace("Z", "+00:00")).timestamp()
        except (AttributeError, ValueError):
            continue
        if ts < since - 5:
            continue
        e = _ERR_RE.search(line)
        text = (e.group(1) if e else line.split("message=", 1)[-1])[:170].replace("\\n", " ")
        found[text] = found.get(text, 0) + 1
    return "; ".join(f"{t}" + (f" (×{n})" if n > 1 else "") for t, n in list(found.items())[:3])


def explain(r_out: str, returncode: int, backend: str, t0: float) -> str:
    """Одной строкой: что именно пошло не так."""
    out = r_out or ""
    parts = []
    if "[pipeline] ТИШИНА" in out:
        parts.append("молчит (процесс жив, вывода нет)")
    elif "[pipeline] ОБЩИЙ ТАЙМАУТ" in out:
        parts.append("превышен общий срок шага")
    elif returncode:
        last = [l for l in out.strip().splitlines() if l.strip()][-1:]
        parts.append(f"exit {returncode}" + (f": {last[0][:200]}" if last else ""))
    else:
        parts.append("завершился, но без результата")
    if backend.startswith("opencode:"):
        why = opencode_reasons(backend.split(":", 1)[1].removeprefix("opencode/"), t0)
        parts.append(f"лог opencode: {why}" if why else "лог opencode: ошибок провайдера нет")
    parts.append(f"получено {len(out.encode('utf-8'))} байт вывода")
    return "; ".join(parts)


def ping_model(model: str, log) -> bool:
    """Короткий запрос до задачи: мёртвая модель отсекается за ~минуту, а не за 10–60 минут тишины."""
    t0 = time.time()
    r = run(["opencode", "run", "-m", model, "--format", "json", "Ответь одним словом: ок"], cwd=ROOT,
            timeout=75, idle_timeout=75)
    if r.returncode == 0 and '"step_finish"' in r.stdout:
        log(f"  связь с {model}: ок за {time.time() - t0:.0f} с")
        return True
    log(f"  связь с {model}: НЕТ — {explain(r.stdout, r.returncode, 'opencode:' + model, t0)}")
    return False


def agent(backend: str, prompt: str, wt: Path, run_dir: Path, tag: str, readonly: bool, timeout: int, log) -> dict:
    """Одна НОВАЯ сессия агента (без памяти о прошлых). backend: local | opencode:<model> | claude:<model>."""
    t0 = time.time()
    if backend.startswith("opencode:"):
        perm = ({"edit": "deny", "webfetch": "deny",
                 "bash": {**{f"{p}*": "allow" for p in READ_BASH}, "*": "deny"}} if readonly else
                {"webfetch": "deny", "bash": {**{f"{p}*": "deny" for p in DENY_BASH}, "*": "allow"}})
        cfg = run_dir / f"{tag}-opencode.json"
        save_json(cfg, {"$schema": "https://opencode.ai/config.json", "permission": perm})
        cmd = ["opencode", "run", "-m", backend.split(":", 1)[1], "--dir", str(wt), "--format", "json", "--auto", prompt]
        env = {"OPENCODE_CONFIG": str(cfg)}
    else:
        if readonly:
            tools = "Read Glob Grep " + " ".join(f"Bash({p}:*)" for p in READ_BASH)
            deny = "Edit Write NotebookEdit WebFetch WebSearch"
        else:
            tools = "Read Edit Write Glob Grep TodoWrite Bash"
            deny = " ".join(f"Bash({p.strip()}:*)" for p in DENY_BASH) + " WebFetch WebSearch"
        head = [str(UNSLOTH), "start", "claude"] if backend == "local" else ["claude", "--model", backend.split(":", 1)[1]]
        cmd = [*head, "--print", prompt, "--output-format", "stream-json", "--verbose", "--strict-mcp-config",
               "--add-dir", str(run_dir), "--allowedTools", tools, "--disallowedTools", deny, "--max-turns", "200"]
        if not readonly:
            cmd += ["--permission-mode", "acceptEdits"]
        env = {}
    log(f"  агент {tag} ({backend}{', только чтение' if readonly else ''})…")
    # Только opencode: локалка может долго молчать на обработке промпта.
    idle = IDLE_MIN * 60 if backend.startswith("opencode:") else None
    r = run(cmd, cwd=wt, env=env, timeout=timeout, idle_timeout=idle)
    (run_dir / f"{tag}.jsonl").write_text(r.stdout, encoding="utf-8")
    st = {"tag": tag, "backend": backend, "seconds": round(time.time() - t0), "exit": r.returncode, **usage(r.stdout)}
    st["limit"] = bool(LIMIT_RE.search(tail(r.stdout, 30))) if r.returncode else False
    log(f"  агент {tag}: exit {r.returncode}, {st['seconds']} с, ходов {st['turns']}, "
        f"токены in/out/cache {st['input_tokens']}/{st['output_tokens']}/{st['cache_read_tokens']}")
    if r.returncode or not st["turns"]:
        st["reason"] = explain(r.stdout, r.returncode, backend, t0)
        log(f"    причина: {st['reason']}")
        (run_dir / f"{tag}.reason.txt").write_text(st["reason"] + "\n\n" + tail(r.stdout, 40), encoding="utf-8")
    return st


def usage(stream: str) -> dict:
    """Токены и финальный текст из stream-json Claude Code или событий opencode."""
    inp = out = cache = turns = 0
    report = ""
    for line in stream.splitlines():
        try:
            d = json.loads(line)
        except json.JSONDecodeError:
            continue
        if d.get("type") == "result":
            u = d.get("usage") or {}
            inp, out = u.get("input_tokens", 0), u.get("output_tokens", 0)
            cache, turns = u.get("cache_read_input_tokens", 0), d.get("num_turns", 0)
            report = d.get("result") or report
        part = d.get("part") if isinstance(d.get("part"), dict) else {}
        if part.get("tokens"):
            t = part["tokens"]
            inp, out = inp + t.get("input", 0), out + t.get("output", 0)
            cache, turns = cache + (t.get("cache") or {}).get("read", 0), turns + 1
        if d.get("type") == "text" and part.get("text"):
            report = part["text"]
    return {"input_tokens": inp, "output_tokens": out, "cache_read_tokens": cache, "turns": turns,
            "report": report[-6000:]}


def backends() -> list[str]:
    mode = get_mode()
    if mode == "pause":
        raise Paused()
    return ["local"] if mode == "local" else [f"opencode:{m}" for m in cloud_models()]


def agent_with_fallback(prompt, wt, run_dir, tag, readonly, timeout, log, ok_check) -> dict:
    """Агент в текущем режиме. Облачные модели перебираются при лимите/ошибке/пустом результате;
    если посреди прогона режим сменили (local → cloud), прогон повторяется уже в новом режиме."""
    for attempt in range(5):
        cands = backends()
        if not cands:
            raise RuntimeError("Все бесплатные модели на паузе после ошибок — позже или `mode local`")
        backend = cands[0]
        if backend == "local":
            ensure_server(log)
        elif backend.startswith("opencode:") and not ping_model(backend.split(":", 1)[1], log):
            note_model(backend.split(":", 1)[1], False)
            if get_mode() == "pause":
                raise Paused()
            continue
        st = agent(backend, prompt, wt, run_dir, f"{tag}-{attempt}" if attempt else tag, readonly, timeout, log)
        good = st["exit"] == 0 and ok_check(st)
        if backend != "local":
            note_model(backend.split(":", 1)[1], good)
        if good:
            return st
        if get_mode() == "pause":
            raise Paused()
        if backend == "local" and get_mode() == "local":
            return st  # локалка отработала, но плохо — разбирается следующий круг
        log(f"  {backend} не справился{' (лимит)' if st['limit'] else ''} — пробую дальше")
    return st


# ───────────────────────────── проверка ─────────────────────────────

def docker_ok() -> bool:
    return run(["docker", "info"], timeout=30).returncode == 0


def verify(wt: Path, log) -> tuple[bool, str]:
    """Сборка и тесты по затронутым модулям. Docker Desktop не запускаем: без него бэкенд проверит CI."""
    notes, ok = [], True
    dirty = git("status", "--porcelain", cwd=wt, check=False)
    if dirty:
        ok = False
        notes.append("Есть незакоммиченные изменения (закоммить или удали):\n" + dirty)
    changed = git("diff", "--name-only", "origin/master...HEAD", cwd=wt, check=False).splitlines()
    if not changed:
        return False, "Коммитов в ветке нет — изменения не сделаны или не закоммичены."
    notes.append("Изменённые файлы:\n" + "\n".join(changed))
    # Версии поднимаются только при мёрже (CLAUDE.md, правило 2) — модели об этом забывают.
    vdiff = git("diff", "-U0", "origin/master...HEAD", "--", "pom.xml", "*/pom.xml",
                "spiritus-android/app/build.gradle.kts", cwd=wt, check=False)
    bumped = [l for l in vdiff.splitlines() if re.match(r"^\+\s*(versionCode|versionName|<version>)", l)]
    if bumped:
        ok = False
        notes.append("НАРУШЕНИЕ: в ветке поднята версия — верни как в origin/master "
                     "(`git checkout origin/master -- <файл>` и коммит):\n" + "\n".join(bumped))
    if any(f.startswith("spiritus-android/") for f in changed):
        log("  проверка: Android testDebugUnitTest assembleDebug…")
        gw = wt / "spiritus-android" / ("gradlew.bat" if WINDOWS else "gradlew")
        r = run([str(gw), "--no-daemon", "-q", "-Dkotlin.compiler.execution.strategy=in-process",
                 "-Dorg.gradle.jvmargs=-Xmx2g", "testDebugUnitTest", "assembleDebug"], cwd=gw.parent, timeout=1800)
        good = r.returncode == 0
        ok &= good
        errs = "\n".join(l for l in r.stdout.splitlines()
                         if re.match(r"^(e:|FAILURE|> Task .*FAILED|.*Test.*FAILED|.*AssertionError)", l))
        notes.append("Android: OK" if good else "Android: FAILED\n" + (errs or tail(r.stdout, 20)))
    backend = [f for f in changed if f.startswith(("spiritus-app/", "spiritus-notification/", "spiritus-media/", "pom.xml"))]
    if backend:
        if not docker_ok():
            notes.append("Бэкенд: Docker не запущен — проверка пропущена, её сделает CI.")
        else:
            tests = sorted({Path(f).stem for f in backend if "/src/test/" in f and f.endswith("Test.java")})
            goal = (["test", "-Dtest=" + ",".join(tests), "-Dsurefire.failIfNoSpecifiedTests=false"]
                    if tests else ["test-compile"])
            log(f"  проверка: бэкенд в Docker ({' '.join(goal)})…")
            src = str(wt).replace("\\", "/")
            r = run(["docker", "run", "--rm", "-v", f"{src}:/src", "-v", "spiritus-m2:/root/.m2", "-w", "/src",
                     "maven:3.9-eclipse-temurin-21", "bash", "-c",
                     "apt-get update -qq >/dev/null && apt-get install -y -qq ffmpeg >/dev/null 2>&1; "
                     f"mvn -B -q {' '.join(goal)}"], timeout=1800, env={"MSYS_NO_PATHCONV": "1"})
            good = r.returncode == 0
            ok &= good
            lines = [l for l in r.stdout.splitlines() if re.search(r"Tests run:|FAIL|expected|ERROR\]|\.java:\[", l)]
            notes.append(f"Бэкенд ({' '.join(goal)}): {'OK' if good else 'FAILED'}\n" + "\n".join(lines[:40]))
    return ok, "\n\n".join(notes)


# ───────────────────────────── одна задача ─────────────────────────────

def commits(wt: Path) -> str:
    return git("log", "--oneline", "origin/master..HEAD", cwd=wt, check=False)


def coder_prompt(run_dir: Path, task_file: str, wt: Path) -> str:
    return (f"Сначала прочитай два файла: {run_dir / 'common.md'} (общие правила) и {run_dir / task_file} "
            f"(задание). Абсолютный путь к worktree: {wt}. Затем выполни задание полностью: изучи код "
            "(только указанные места, кусками), внеси правки, запусти проверку, закоммить. НЕ пушь. "
            "В конце — краткий отчёт.")


def get_brief(issue: int, issue_text: str, comments, wt: Path, run_dir: Path, brief_arg, log) -> str:
    saved = ROOT / "briefs" / f"{issue}.md"
    if brief_arg:
        return Path(brief_arg).read_text(encoding="utf-8")
    for c in reversed(comments or []):  # бриф надзирателя в issue
        if c.get("body", "").lstrip().startswith("## Бриф"):
            log("Бриф — из комментария в issue")
            return c["body"]
    if saved.exists():
        log("Бриф — сохранённый с прошлого прогона")
        return saved.read_text(encoding="utf-8")
    log("Бриф пишет сам кодер (отдельная сессия, только чтение)…")
    p = (HERE / "brief-prompt.md").read_text(encoding="utf-8")
    (run_dir / "brief-prompt.md").write_text(p.replace("{ISSUE}", str(issue)).replace("{ISSUE_TEXT}", issue_text),
                                             encoding="utf-8")
    st = agent_with_fallback(f"Прочитай {run_dir / 'brief-prompt.md'} и выполни. Ответь только текстом брифа.",
                             wt, run_dir, "brief", True, 40 * 60, log, lambda s: len(s["report"]) > 300)
    brief = st["report"].strip()
    if len(brief) < 300:
        raise RuntimeError("Бриф не получился:\n" + brief[:1500])
    return brief


def run_task(issue: int, a, log_main=None) -> dict:
    stamp = dt.datetime.now().strftime("%Y%m%d-%H%M%S")
    run_dir = ROOT / "runs" / f"{issue}-{stamp}"
    run_dir.mkdir(parents=True, exist_ok=True)
    log = Log(run_dir / "pipeline.log", *([log_main] if log_main else []))
    report = {"issue": issue, "started": stamp, "mode": get_mode(), "steps": []}
    save = lambda: save_json(run_dir / "report.json", report)

    iss = gh_json("issue", "view", str(issue), "--json", "title,body,labels,comments")
    title = iss["title"]
    issue_text = f"{title}\n\n{iss.get('body') or ''}" + "".join(
        f"\n\nКомментарий: {c['body']}" for c in iss.get("comments") or []
        if not c["body"].lstrip().startswith("## Бриф"))
    is_bug = any(l["name"] == "bug" for l in iss.get("labels") or [])
    branch = f"{'fix' if is_bug else 'feature'}/{issue}-{slugify(title)}"
    wt = ROOT / f"wt-{issue}"
    log(f"#{issue} «{title}» → {branch} (режим {get_mode()}), отчёт {run_dir}")
    git("fetch", "-q", "origin")
    if not wt.exists():
        exists = run(["git", "rev-parse", "--verify", "-q", branch], cwd=REPO).returncode == 0
        git("worktree", "add", "-q", *([str(wt), branch] if exists else ["-b", branch, str(wt), "origin/master"]))
    else:
        log("worktree уже есть — продолжаю в нём")
    report.update(branch=branch, worktree=str(wt), title=title)

    backend_rule = ("Docker запущен. Гоняй ТОЛЬКО затронутый тест-класс, вывод фильтруй:\n"
                    f"    `MSYS_NO_PATHCONV=1 docker run --rm -v \"{str(wt).replace(chr(92), '/')}:/src\" -v spiritus-m2:/root/.m2 "
                    "-w /src maven:3.9-eclipse-temurin-21 bash -c \"apt-get update -qq >/dev/null && apt-get install -y -qq "
                    "ffmpeg >/dev/null 2>&1; mvn -B -pl spiritus-app test -Dtest=ИмяТестКласса 2>&1 | grep -E "
                    "'Tests run:|FAIL|expected|ERROR\\]|\\.java:\\[' | head -40\"`\n"
                    "    Не больше 3 прогонов; полный набор прогонит CI."
                    if docker_ok() else
                    "Docker не запущен и запускать его нельзя: бэкенд-тесты не гоняй, проверь только, что код "
                    "очевидно компилируется (импорты, сигнатуры); тесты напиши — их прогонит CI.")
    common = (HERE / "common.md").read_text(encoding="utf-8")
    for k, v in {"{WT}": str(wt), "{BRANCH}": branch, "{ISSUE}": str(issue),
                 "{DATE}": dt.date.today().isoformat(), "{BACKEND_RULE}": backend_rule}.items():
        common = common.replace(k, v)
    (run_dir / "common.md").write_text(common, encoding="utf-8")

    brief = get_brief(issue, issue_text, iss.get("comments"), wt, run_dir, getattr(a, "brief", None), log)
    (ROOT / "briefs").mkdir(exist_ok=True)
    (ROOT / "briefs" / f"{issue}.md").write_text(brief, encoding="utf-8")
    (run_dir / "task.md").write_text(brief, encoding="utf-8")
    save()

    deadline = time.time() + a.max_minutes * 60
    task_file, approved, ok, vtext, reviews = "task.md", False, False, "", []
    for rnd in range(a.rounds + 1):
        if rnd > 0 or not commits(wt):  # повторный запуск с готовыми коммитами начинаем с проверки
            st = agent_with_fallback(coder_prompt(run_dir, task_file, wt), wt, run_dir, f"coder-r{rnd}", False,
                                     a.coder_timeout * 60, log, lambda s: bool(commits(wt)))
            report["steps"].append({"step": "coder", "round": rnd, **st})
            save()
        ok, vtext = verify(wt, log)
        (run_dir / f"verify-r{rnd}.txt").write_text(vtext, encoding="utf-8")
        report["steps"].append({"step": "verify", "round": rnd, "ok": ok})
        log(f"Круг {rnd}: проверка {'зелёная' if ok else 'КРАСНАЯ'}")
        if ok:
            # Самопроверка: НОВАЯ сессия, о работе кодера знает только бриф и дифф.
            p = (HERE / "review-prompt.md").read_text(encoding="utf-8")
            for k, v in {"{BRANCH}": branch, "{ISSUE}": str(issue), "{ISSUE_TEXT}": issue_text,
                         "{BRIEF}": brief, "{VERIFY}": vtext[-5000:]}.items():
                p = p.replace(k, v)
            (run_dir / f"review-r{rnd}.md").write_text(p, encoding="utf-8")
            st = agent_with_fallback(f"Прочитай {run_dir / f'review-r{rnd}.md'} и выполни. Ответь только JSON.",
                                     wt, run_dir, f"selfreview-r{rnd}", True, 30 * 60, log,
                                     lambda s: last_verdict(s["report"]) is not None)
            verdict = last_verdict(st["report"]) or {"verdict": "fix", "summary": "ревьюер не дал вердикт",
                                                     "findings": []}
            verdict.update(round=rnd, backend=st["backend"])
            reviews.append(verdict)
            report["steps"].append({"step": "selfreview", "round": rnd, "verdict": verdict,
                                    **{k: v for k, v in st.items() if k != "report"}})
            save_json(run_dir / f"review-r{rnd}.json", verdict)
            log(f"Самопроверка: {verdict['verdict']} — {verdict.get('summary', '')}")
            if verdict["verdict"] in ("approve", "escalate"):
                approved = verdict["verdict"] == "approve"
                break
            items = "\n".join(f"{i + 1}. [{f.get('severity')}] {f.get('file')}:{f.get('line')} — {f.get('problem')} "
                              f"→ {f.get('fix')}" for i, f in enumerate(verdict.get("findings") or []))
            fix_body = f"Независимый ревьюер нашёл:\n\n{items or verdict.get('summary')}\n\nИсправь только это."
        else:
            fix_body = f"Автоматическая проверка НЕ прошла:\n\n```\n{vtext[-6000:]}\n```\n\nИсправь."
        save()
        if rnd == a.rounds or time.time() > deadline:
            log("Лимит кругов/времени исчерпан")
            break
        task_file = f"fix-r{rnd + 1}.md"
        (run_dir / task_file).write_text(
            f"# Доработка задачи #{issue}\n\nИсходное задание — {run_dir / 'task.md'} (прочитай). "
            "Твои прошлые коммиты уже в ветке (`git log origin/master..HEAD`, `git diff origin/master...HEAD`).\n\n"
            f"{fix_body}\n\nПрогони проверку и закоммить (не пушь).", encoding="utf-8")

    if not commits(wt):
        report["final"] = "no-commits"
        save()
        log("Кодер ничего не закоммитил — PR не создаю")
        return report
    report["final"] = "approved" if approved and ok else ("red" if not ok else "needs-review")
    report["pr"] = publish(issue, branch, wt, report, reviews, ok, approved, vtext, log)
    save()
    return report


def publish(issue, branch, wt, report, reviews, ok, approved, vtext, log) -> str:
    git("push", "-q", "-u", "origin", branch, cwd=wt)
    coders = [s for s in report["steps"] if s["step"] == "coder"]
    rev_lines = "\n".join(
        f"- круг {v['round']} ({v.get('backend')}): **{v['verdict']}** — {v.get('summary', '')}"
        + "".join(f"\n  - [{f.get('severity')}] `{f.get('file')}:{f.get('line')}` {f.get('problem')}"
                  for f in v.get("findings") or [])
        for v in reviews) or "- не было (проверка не прошла)"
    status = ("✅ проверка зелёная, самопроверка одобрила" if approved and ok else
              "⚠️ проверка зелёная, самопроверка НЕ одобрила — смотреть внимательно" if ok else
              "❌ проверка красная")
    body = (f"Closes #{issue}\n{PR_MARK}\n\n**Конвейер:** {status}. Нужна финальная ревизия Claude перед мёржем.\n\n"
            f"**Самопроверка (свежие агенты):**\n{rev_lines}\n\n"
            f"**Отчёт кодера:**\n\n{(coders[-1].get('report') if coders else '')[:3500]}\n\n"
            f"<details><summary>Проверка</summary>\n\n```\n{vtext[-2500:]}\n```\n</details>\n\n"
            f"Кодеры: {', '.join(sorted({s['backend'] for s in coders})) or '—'}; "
            f"{len(coders)} прогон(а), {sum(s['seconds'] for s in coders) // 60} мин. Версии не поднимались.\n\n"
            "🤖 Generated with [Claude Code](https://claude.com/claude-code)")
    first = git("log", "--reverse", "--format=%s", "origin/master..HEAD", cwd=wt).splitlines()[0]
    title = re.sub(r"\s*\(#\d+\)\s*$", "", first) + f" (#{issue})"
    existing = gh_json("pr", "list", "--head", branch, "--state", "open", "--json", "url")
    if existing:
        url = existing[0]["url"]
        run(["gh", "pr", "comment", url, "--body-file", "-"], cwd=wt, stdin=body, check=True)
    else:
        out = run(["gh", "pr", "create", "--base", "master", "--head", branch, "--title", title,
                   *([] if approved and ok else ["--draft"]), "--body-file", "-"], cwd=wt, stdin=body, check=True).stdout
        url = (re.findall(r"https://github\.com/\S+/pull/\d+", out) or [out.strip()])[-1]
    log(f"PR: {url}")
    return url


# ───────────────────────────── очередь и команды ─────────────────────────────

STATE = ROOT / "state.json"


def open_pipeline_prs() -> list[dict]:
    prs = gh_json("pr", "list", "--state", "open", "--json", "number,title,url,isDraft,body,headRefName")
    return [p for p in prs if PR_MARK in (p.get("body") or "")]


def queue_issues() -> list[dict]:
    issues = gh_json("issue", "list", "--label", QUEUE_LABEL, "--state", "open", "--limit", "100",
                     "--json", "number,title")
    done = load_json(STATE, {}).get("done", {})
    busy = {int(m.group(1)) for p in open_pipeline_prs() if (m := re.match(r"\w+/(\d+)-", p["headRefName"]))}
    return sorted((i for i in issues if i["number"] not in busy and str(i["number"]) not in done),
                  key=lambda i: i["number"])


def mark_done(issue: int, info: dict):
    state = load_json(STATE, {})
    state.setdefault("done", {})[str(issue)] = {**info, "at": dt.datetime.now().isoformat(timespec="minutes")}
    save_json(STATE, state)


def cmd_queue(a):
    log = Log(ROOT / "queue.log")
    log(f"Очередь запущена (метка `{QUEUE_LABEL}`, режим {get_mode()}). Переключение: pipeline.py mode local|cloud|pause")
    idle_since = time.time()
    try:
        while get_mode() != "pause":
            if get_mode() != "local":
                stop_server(log)
            todo = queue_issues()
            waiting = len(open_pipeline_prs())
            if not todo or waiting >= a.max_open:
                why = "очередь пуста" if not todo else f"{waiting} PR ждут финального ревью (лимит {a.max_open})"
                if a.once:
                    log(why.capitalize() + " — выхожу (--once)")
                    break
                if time.time() - idle_since > 10 * 60:
                    stop_server(log)  # простаиваем — отдать RAM/VRAM
                log(why.capitalize() + " — проверю снова через 15 мин")
                for _ in range(90):
                    time.sleep(10)
                    if get_mode() == "pause":
                        break
                continue
            issue = todo[0]["number"]
            try:
                r = run_task(issue, a, ROOT / "queue.log")
                mark_done(issue, {"final": r.get("final"), "pr": r.get("pr")})
            except Paused:
                log(f"#{issue}: пауза — worktree сохранён, продолжу при следующем запуске")
                break
            except Exception as e:  # одна задача не должна ронять очередь
                log(f"#{issue}: ошибка — {e}")
                mark_done(issue, {"final": "error", "error": str(e)[:500]})
            idle_since = time.time()
        else:
            log("Режим pause — очередь остановлена")
    finally:
        stop_server(log)


def cmd_status(_):
    print(f"Режим: {get_mode()}  (Strata {'запущена' if studio_up() else 'не запущена'})")
    stats, now = load_json(STATS, {}), time.time()
    print("Бесплатные модели (ok/fail, ⏸ — на паузе):", ", ".join(
        f"{m.split('/')[-1]} {stats.get(m, {}).get('ok', 0)}/{stats.get(m, {}).get('fail', 0)}"
        f"{' ⏸' if stats.get(m, {}).get('cooldown_until', 0) > now else ''}"
        for m in load_json(ROOT / "models.json", {}).get("cloud") or CLOUD_MODELS))
    print("Очередь:", ", ".join(f"#{i['number']} {i['title']}" for i in queue_issues()) or "пусто")
    print("PR конвейера, ждут финального ревью:")
    for p in open_pipeline_prs():
        print(f"  {'[draft] ' if p['isDraft'] else ''}{p['url']}  {p['title']}")
    bad = {k: v for k, v in load_json(STATE, {}).get("done", {}).items() if v.get("final") in ("error", "no-commits")}
    if bad:
        print("Не вышло (удалить из state.json, чтобы повторить):", ", ".join(f"#{k} {v['final']}" for k, v in bad.items()))


def cmd_mode(a):
    if a.value:
        MODE_FILE.write_text(a.value, encoding="utf-8")
        if a.value != "local":
            stop_server()
    print(f"Режим: {get_mode()}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("mode").add_argument("value", nargs="?", choices=["local", "cloud", "pause"])
    sub.add_parser("status")
    for name in ("run", "queue"):
        p = sub.add_parser(name)
        if name == "run":
            p.add_argument("issue", type=int)
            p.add_argument("--brief", help="готовый бриф (Markdown)")
        else:
            p.add_argument("--once", action="store_true", help="выйти, когда очередь пуста")
            p.add_argument("--max-open", type=int, default=5, help="не брать новые задачи, пока столько PR ждут ревью")
        p.add_argument("--rounds", type=int, default=3, help="кругов доработки после первой попытки")
        p.add_argument("--max-minutes", type=int, default=120, help="время на задачу (новые круги не начинаются)")
        p.add_argument("--coder-timeout", type=int, default=60, help="минут на один прогон кодера")
    a = ap.parse_args()
    ROOT.mkdir(parents=True, exist_ok=True)
    if a.cmd == "mode":
        return cmd_mode(a)
    if a.cmd == "status":
        return cmd_status(a)
    if a.cmd == "queue":
        return cmd_queue(a)
    try:
        r = run_task(a.issue, a)
        print(json.dumps({k: r.get(k) for k in ("final", "pr")}, ensure_ascii=False))
    except Paused:
        print("Пауза — worktree сохранён, повторный run продолжит")
    finally:
        stop_server()


if __name__ == "__main__":
    main()
