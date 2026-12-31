#!/usr/bin/env python3
"""Детерминированная правка spiritus.llmflow и sync.manifest.json.

Заменяет «агент пишет одноразовый скрипт на каждую задачу». Сохраняет формат
файла как есть (LF/CRLF), поэтому diff минимальный.

Команды (из корня репозитория):
  list  [--grep TEXT] [--limit N]           — узлы архитектуры: id, label, template_version
  show  --node ID                           — заметки узла, версия в манифесте
  note  --node ID --issue N --kind K --text "…" [--notes "…"] [--slug S] [--replace] [--dry-run]
                                            — правка узла: заметки, template_version+1,
                                              changelog, expected_version, spec_version+1
  dedupe-changelog [--dry-run]              — повторные id changelog → <id>_2, <id>_3 (записи и версии не меняются)
  check [--strict]                          — парсинг файлов, уникальность changelog,
                                              расхождения версий (предупреждения; с --strict — ошибка, как в CI)
  sync --issue N [--dry-run]                — выровнять expected_version по template_version (+spec_version, changelog)

  Новые элементы (#702; нужен редактор llm-flow, см. ниже):
  add-node  --id ID --type T --label L --notes "…" --issue N --kind K --text "…"
            [--desc "…"] [--diagram arch_main] [--group GRP] [--x X --y Y] [--dry-run]
  add-edge  --from A --to B --type T --issue N [--label "…"] [--seq S] [--id ID] [--kind K] [--text "…"] [--dry-run]
  edit-edge --id ID --issue N [--type T] [--label "…"] [--seq S] [--kind K] [--text "…"] [--dry-run]
  add-group --label L --members ID… --issue N [--microservice] [--id GRP] [--color #RRGGBB]
            [--kind K] [--text "…"] [--dry-run]
            — объект строится классами редактора (llmflow.model.Node/Edge/Group(...).to_dict()),
              дописывается в файл без пересериализации остального; changelog, spec_version+1,
              узел — в sync.manifest.json (expected_version = template_version = 1).

Редактор llm-flow (https://github.com/Lazarus-Tech-lab/llm-flow) — зависимость харнесса
только для add-* и проверки check моделью редактора: путь из LLMFLOW_EDITOR или клон
в .harness/llm-flow (корень репозитория или основного checkout'а), закреплённый
коммитом EDITOR_COMMIT. Без редактора list/show/note/check работают как раньше.

Пути файлов для тестов: SPIRITUS_LLMFLOW, SPIRITUS_MANIFEST.

Правило проекта (CLAUDE.md, правило 1): любое изменение кода отражается в llmflow.
"""
import argparse
import difflib
import json
import os
import subprocess
import sys
import types
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LF_PATH = Path(os.environ.get("SPIRITUS_LLMFLOW") or ROOT / "spiritus.llmflow")
MF_PATH = Path(os.environ.get("SPIRITUS_MANIFEST") or ROOT / "sync.manifest.json")

EDITOR_REPO = "Lazarus-Tech-lab/llm-flow"
EDITOR_COMMIT = "1c72cf0a35556a8cce418c7a0ba8ef864117eed9"
_editor = None


def _editor_candidates():
    env = os.environ.get("LLMFLOW_EDITOR")
    if env:
        return [Path(env)]
    cands = [ROOT / ".harness" / "llm-flow"]
    try:  # worktree: клон лежит в основном checkout'е
        common = subprocess.run(["git", "rev-parse", "--path-format=absolute", "--git-common-dir"],
                                cwd=ROOT, capture_output=True, text=True, check=True).stdout.strip()
        main = Path(common).parent / ".harness" / "llm-flow"
        if main not in cands:
            cands.append(main)
    except (OSError, subprocess.CalledProcessError):
        pass
    return cands


def _editor_head(path: Path):
    """Коммит клона без вызова git (только чтение .git)."""
    git = path / ".git"
    try:
        head = (git / "HEAD").read_text().strip()
        if not head.startswith("ref: "):
            return head
        ref = head[5:]
        if (git / ref).exists():
            return (git / ref).read_text().strip()
        for line in (git / "packed-refs").read_text().splitlines():
            if line.endswith(" " + ref):
                return line.split()[0]
    except OSError:
        pass
    return None


def load_editor(required: bool):
    """Модули редактора: (model, validation) или None. PySide6 не нужен — подкладываем заглушку."""
    global _editor
    if _editor is not None:
        return _editor
    path = next((p for p in _editor_candidates() if (p / "llmflow" / "model.py").exists()), None)
    if path is None:
        if not required:
            return None
        sys.exit(
            "Редактор llm-flow не найден (LLMFLOW_EDITOR или .harness/llm-flow).\n"
            "Владельцу — склонировать в корень основного checkout'а:\n"
            f"  gh repo clone {EDITOR_REPO} .harness/llm-flow\n"
            f"  git -C .harness/llm-flow checkout {EDITOR_COMMIT}\n"
            "или запустить с LLMFLOW_EDITOR=<путь к клону>.")
    head = _editor_head(path)
    if head and head != EDITOR_COMMIT:
        print(f"! редактор {path}: коммит {head[:12]}, закреплён {EDITOR_COMMIT[:12]}", file=sys.stderr)
    if "PySide6.QtCore" not in sys.modules:
        qt = types.ModuleType("PySide6.QtCore")

        class QObject:  # noqa: D401 — заглушка для llmflow.i18n
            def __init__(self, *a, **k):
                pass

        qt.QObject = QObject
        qt.Signal = lambda *a, **k: None
        pyside = types.ModuleType("PySide6")
        pyside.QtCore = qt
        sys.modules.setdefault("PySide6", pyside)
        sys.modules["PySide6.QtCore"] = qt
    sys.path.insert(0, str(path))
    try:
        from llmflow import model, validation  # type: ignore
    except Exception as e:  # noqa: BLE001
        if not required:
            print(f"! редактор llm-flow не загрузился: {e}", file=sys.stderr)
            return None
        sys.exit(f"Редактор llm-flow ({path}) не загрузился: {e}")
    _editor = (model, validation)
    return _editor


def load(path: Path):
    raw = path.read_bytes()
    crlf = b"\r\n" in raw
    return json.loads(raw.decode("utf-8")), crlf


def save(path: Path, data, crlf: bool):
    text = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    if crlf:
        text = text.replace("\n", "\r\n")
    path.write_bytes(text.encode("utf-8"))


def nodes_of(llmflow):
    return llmflow["diagrams"][0]["nodes"]


def find_node(llmflow, node_id):
    for n in nodes_of(llmflow):
        if n.get("id") == node_id:
            return n
    ids = [n.get("id", "") for n in nodes_of(llmflow)]
    close = difflib.get_close_matches(node_id, ids, n=5, cutoff=0.4)
    hint = f" Похожие: {', '.join(close)}" if close else ""
    sys.exit(f"Узел '{node_id}' не найден.{hint}")


def cmd_list(args):
    llmflow, _ = load(LF_PATH)
    rows = nodes_of(llmflow)
    if args.grep:
        g = args.grep.lower()
        rows = [n for n in rows if g in (n.get("id", "") + " " + str(n.get("label", ""))).lower()]
    for n in rows[: args.limit]:
        print(f"{n.get('id')}\t{n.get('type', '')}\tv{n.get('template_version', 0)}\t{n.get('label', '')}")
    print(f"# всего: {len(rows)}", file=sys.stderr)


def cmd_show(args):
    llmflow, _ = load(LF_PATH)
    manifest, _ = load(MF_PATH)
    n = find_node(llmflow, args.node)
    el = manifest.get("intent", {}).get("elements", {}).get(args.node, {})
    print(f"id: {n.get('id')}  type: {n.get('type', '')}  label: {n.get('label', '')}")
    print(f"template_version: {n.get('template_version', 0)}  expected_version (manifest): {el.get('expected_version', '—')}")
    if n.get("desc"):
        print(f"desc: {str(n['desc'])[:300]}")
    notes = str(n.get("notes") or "")
    print(f"notes ({len(notes)} симв.): {notes[-600:]}")


def cmd_note(args):
    llmflow, crlf_lf = load(LF_PATH)
    manifest, crlf_mf = load(MF_PATH)
    node = find_node(llmflow, args.node)

    old_v = int(node.get("template_version") or 0)
    new_v = old_v + 1
    notes_add = args.notes or args.text
    if args.replace:  # #702: исправление фактов — заметки целиком
        node["notes"] = notes_add.strip()
    else:
        node["notes"] = ((node.get("notes") or "").rstrip() + " " + notes_add).strip()
    node["template_version"] = new_v

    base_id = f"changelog_{args.issue}_{args.slug or args.kind}"
    cid, k = base_id, 2
    existing = {c.get("id") for c in llmflow.get("changelog", [])}
    while cid in existing:
        cid, k = f"{base_id}_{k}", k + 1
    llmflow.setdefault("changelog", []).append({
        "id": cid,
        "at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "kind": args.kind,
        "text": args.text,
    })

    elements = manifest.setdefault("intent", {}).setdefault("elements", {})
    if args.node in elements:
        elements[args.node]["expected_version"] = new_v
    else:
        print(f"! в sync.manifest.json нет элемента '{args.node}' — версия не записана", file=sys.stderr)
    project = manifest["intent"].setdefault("project_info", {})
    project["spec_version"] = int(project.get("spec_version") or 0) + 1

    print(f"{args.node}: template_version {old_v} → {new_v}; changelog {cid}; spec_version {project['spec_version']}")
    if args.dry_run:
        print("dry-run: файлы не записаны")
        return
    save(LF_PATH, llmflow, crlf_lf)
    save(MF_PATH, manifest, crlf_mf)


def cmd_dedupe_changelog(args):
    """Переименовывает повторные id в changelog (<id>_2, <id>_3…), записи не удаляет.

    Версии (template_version/spec_version) не трогает: это починка метаданных.
    """
    llmflow, crlf = load(LF_PATH)
    changelog = llmflow.get("changelog", [])
    used = {c.get("id") for c in changelog}
    seen = set()
    renamed = []
    for c in changelog:
        cid = c.get("id")
        if cid not in seen:
            seen.add(cid)
            continue
        k = 2
        while f"{cid}_{k}" in used:
            k += 1
        new_id = f"{cid}_{k}"
        c["id"] = new_id
        used.add(new_id)
        seen.add(new_id)
        renamed.append((cid, new_id))
    for old, new in renamed:
        print(f"{old} → {new}")
    print(f"переименовано: {len(renamed)}")
    if args.dry_run or not renamed:
        if args.dry_run:
            print("dry-run: файл не записан")
        return
    save(LF_PATH, llmflow, crlf)


def cmd_sync(args):
    """#591: expected_version := template_version для всех узлов с расхождением; запись в changelog."""
    llmflow, _ = load(LF_PATH)
    manifest, crlf = load(MF_PATH)
    elements = manifest.get("intent", {}).get("elements", {})
    fixed = []
    for n in nodes_of(llmflow):
        el = elements.get(n.get("id"))
        tv = int(n.get("template_version") or 0)
        if el and int(el.get("expected_version") or 0) != tv:
            fixed.append(f"{n.get('id')} {el.get('expected_version')}→{tv}")
            el["expected_version"] = tv
    print(f"выровнено: {len(fixed)} {fixed}")
    if args.dry_run or not fixed:
        return
    project = manifest["intent"].setdefault("project_info", {})
    project["spec_version"] = int(project.get("spec_version") or 0) + 1
    save(MF_PATH, manifest, crlf)
    llmflow, crlf_lf = load(LF_PATH)
    base_id, cid, k = f"changelog_{args.issue}_sync", f"changelog_{args.issue}_sync", 2
    existing = {c.get("id") for c in llmflow.get("changelog", [])}
    while cid in existing:
        cid, k = f"{base_id}_{k}", k + 1
    llmflow.setdefault("changelog", []).append({
        "id": cid, "at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"), "kind": "chore",
        "text": "Выравнивание expected_version по template_version после слияний: " + ", ".join(fixed)})
    save(LF_PATH, llmflow, crlf_lf)


def find_diagram(llmflow, diagram_id):
    for d in llmflow.get("diagrams", []):
        if d.get("id") == diagram_id:
            return d
    sys.exit(f"Диаграмма '{diagram_id}' не найдена: {[d.get('id') for d in llmflow.get('diagrams', [])]}")


def _all_ids(diagram):
    return {x.get("id") for key in ("nodes", "edges", "groups") for x in diagram.get(key, [])}


def _append_changelog(llmflow, model, issue, slug, kind, text):
    base_id = f"changelog_{issue}_{slug}"
    cid, k = base_id, 2
    existing = {c.get("id") for c in llmflow.get("changelog", [])}
    while cid in existing:
        cid, k = f"{base_id}_{k}", k + 1
    entry = model.ChangelogEntry(id=cid, at=datetime.now().strftime("%Y-%m-%d %H:%M:%S"), kind=kind, text=text)
    llmflow.setdefault("changelog", []).append(entry.to_dict())
    return cid


def _bump_spec(manifest):
    project = manifest.setdefault("intent", {}).setdefault("project_info", {})
    project["spec_version"] = int(project.get("spec_version") or 0) + 1
    return project["spec_version"]


def _finish(args, llmflow, crlf_lf, manifest, crlf_mf, msg, new_ids=()):
    res = validate_with_editor(llmflow)
    bad = [i for i in (res[0] if res else []) if i.element_id in new_ids]
    if bad:  # не пишем то, что редактор считает invalid
        sys.exit("Валидатор редактора отклонил:\n" + "\n".join(f"  {i.code} [{i.element_id}]: {i.message}" for i in bad))
    print(msg)
    if args.dry_run:
        print("dry-run: файлы не записаны")
        return
    save(LF_PATH, llmflow, crlf_lf)
    save(MF_PATH, manifest, crlf_mf)


def _move_to_group(diagram, node, group_id):
    """Узел состоит максимум в одной группе: убрать из прежней, добавить в новую."""
    for g in diagram.get("groups", []):
        if node["id"] in g.get("member_ids", []) and g.get("id") != group_id:
            g["member_ids"].remove(node["id"])
    if group_id:
        g = next((g for g in diagram.get("groups", []) if g.get("id") == group_id), None)
        if g is None:
            sys.exit(f"Группа '{group_id}' не найдена: {[g.get('id') for g in diagram.get('groups', [])]}")
        if node["id"] not in g["member_ids"]:
            g["member_ids"].append(node["id"])
    node["group_id"] = group_id or None


def cmd_add_node(args):
    model, _ = load_editor(required=True)
    if args.type not in model.NODE_TYPES or args.type in model.CANVAS_ONLY_TYPES:
        sys.exit(f"Тип узла '{args.type}' недопустим на архитектурной схеме")
    llmflow, crlf_lf = load(LF_PATH)
    manifest, crlf_mf = load(MF_PATH)
    diagram = find_diagram(llmflow, args.diagram)
    if args.id in _all_ids(diagram):
        sys.exit(f"Id '{args.id}' уже есть в диаграмме {args.diagram}")
    nodes = diagram.setdefault("nodes", [])
    x, y = args.x, args.y
    if x is None or y is None:  # по умолчанию — новый ряд под схемой
        x = 40.0 if x is None else x
        y = (max((float(n.get("y", 0)) + float(n.get("height", 78)) for n in nodes), default=0) + 120) if y is None else y
    node = model.Node(id=args.id, type=args.type, label=args.label, x=x, y=y,
                      notes=args.notes, desc=args.desc or "", template_version=1).to_dict()
    nodes.append(node)
    if args.group:
        _move_to_group(diagram, node, args.group)
    elements = manifest.setdefault("intent", {}).setdefault("elements", {})
    elements[args.id] = {"element_id": args.id, "kind": args.type, "expected_version": 1, "expected_files": []}
    cid = _append_changelog(llmflow, model, args.issue, args.slug or f"{args.kind}_{args.id}", args.kind, args.text)
    sv = _bump_spec(manifest)
    _finish(args, llmflow, crlf_lf, manifest, crlf_mf,
            f"+ узел {args.id} ({args.type}) в {args.diagram}; changelog {cid}; spec_version {sv}", (args.id,))


def _short(node_id):
    return node_id[5:] if node_id.startswith("arch_") else node_id


def cmd_add_edge(args):
    model, _ = load_editor(required=True)
    if args.type not in model.EDGE_TYPES:
        sys.exit(f"Тип связи '{args.type}' недопустим: {sorted(model.EDGE_TYPES)}")
    llmflow, crlf_lf = load(LF_PATH)
    manifest, crlf_mf = load(MF_PATH)
    diagram = find_diagram(llmflow, args.diagram)
    node_ids = {n.get("id") for n in diagram.get("nodes", [])}
    for nid in (args.source, args.target):
        if nid not in node_ids:
            close = difflib.get_close_matches(nid, sorted(node_ids), n=5, cutoff=0.4)
            sys.exit(f"Узел '{nid}' не найден в {args.diagram}." + (f" Похожие: {', '.join(close)}" if close else ""))
    edges = diagram.setdefault("edges", [])
    if any(e.get("source") == args.source and e.get("target") == args.target and e.get("type") == args.type for e in edges):
        sys.exit(f"Связь {args.source} → {args.target} ({args.type}) уже есть")
    eid = args.id or f"arch_e_{_short(args.source)}_{_short(args.target)}"
    if eid in _all_ids(diagram):
        sys.exit(f"Id '{eid}' уже есть в диаграмме — задайте --id")
    edges.append(model.Edge(id=eid, source=args.source, target=args.target, type=args.type,
                            label=args.label or "", sequence=args.seq or "").to_dict())
    text = args.text or f"Связь {args.source} → {args.target} ({args.type}){': ' + args.label if args.label else ''}."
    cid = _append_changelog(llmflow, model, args.issue, args.slug or f"{args.kind}_{eid}", args.kind, text)
    sv = _bump_spec(manifest)
    _finish(args, llmflow, crlf_lf, manifest, crlf_mf, f"+ связь {eid}; changelog {cid}; spec_version {sv}", (eid,))


def cmd_edit_edge(args):
    model, _ = load_editor(required=True)
    if args.type and args.type not in model.EDGE_TYPES:
        sys.exit(f"Тип связи '{args.type}' недопустим: {sorted(model.EDGE_TYPES)}")
    llmflow, crlf_lf = load(LF_PATH)
    manifest, crlf_mf = load(MF_PATH)
    diagram = find_diagram(llmflow, args.diagram)
    edge = next((e for e in diagram.get("edges", []) if e.get("id") == args.id), None)
    if edge is None:
        sys.exit(f"Связь '{args.id}' не найдена в {args.diagram}")
    changes = []
    for key, val in (("type", args.type), ("label", args.label), ("sequence", args.seq)):
        if val is not None and edge.get(key) != val:
            changes.append(f"{key}: {edge.get(key)!r} → {val!r}")
            edge[key] = val
    if not changes:
        sys.exit("Нечего менять")
    text = args.text or f"Связь {args.id}: " + "; ".join(changes) + "."
    cid = _append_changelog(llmflow, model, args.issue, args.slug or f"{args.kind}_{args.id}", args.kind, text)
    sv = _bump_spec(manifest)
    _finish(args, llmflow, crlf_lf, manifest, crlf_mf, f"~ связь {args.id}: {'; '.join(changes)}; changelog {cid}; spec_version {sv}",
            (args.id,))


def cmd_add_group(args):
    model, _ = load_editor(required=True)
    llmflow, crlf_lf = load(LF_PATH)
    manifest, crlf_mf = load(MF_PATH)
    diagram = find_diagram(llmflow, args.diagram)
    nodes = {n.get("id"): n for n in diagram.get("nodes", [])}
    missing = [m for m in args.members if m not in nodes]
    if missing:
        sys.exit(f"Узлы не найдены: {missing}")
    gid = args.id or "grp_" + "".join(ch if ch.isalnum() else "_" for ch in args.label.lower()).strip("_")
    if gid in _all_ids(diagram):
        sys.exit(f"Id '{gid}' уже есть в диаграмме — задайте --id")
    kw = {"color": args.color} if args.color else {}
    diagram.setdefault("groups", []).append(
        model.Group(id=gid, title=args.label, member_ids=[], is_microservice=args.microservice, **kw).to_dict())
    for m in args.members:
        _move_to_group(diagram, nodes[m], gid)
    text = args.text or (f"Группа «{args.label}»{' (микросервис)' if args.microservice else ''}: "
                         + ", ".join(args.members) + ".")
    cid = _append_changelog(llmflow, model, args.issue, args.slug or f"{args.kind}_{gid}", args.kind, text)
    sv = _bump_spec(manifest)
    _finish(args, llmflow, crlf_lf, manifest, crlf_mf,
            f"+ группа {gid} ({len(args.members)} узл.); changelog {cid}; spec_version {sv}", (gid, *args.members))


def validate_with_editor(llmflow):
    """#702: модель редактора + llmflow/validation.py. -> (invalid, incomplete) или None без редактора."""
    ed = load_editor(required=False)
    if ed is None:
        return None
    model, validation = ed
    report = validation.validate_project(model.Project.from_dict(llmflow))
    invalid = [i for i in report.issues if i.severity == "invalid"]
    incomplete = [i for i in report.issues if i.severity == "incomplete"]
    return invalid, incomplete


def cmd_check(_args):
    errors = []
    try:
        llmflow, _ = load(LF_PATH)
        manifest, _ = load(MF_PATH)
    except (OSError, json.JSONDecodeError) as e:
        sys.exit(f"Ошибка разбора: {e}")
    ids = [c.get("id") for c in llmflow.get("changelog", [])]
    dup = {i for i in ids if ids.count(i) > 1}
    if dup:
        errors.append(f"дубли changelog id: {sorted(dup)}")
    elements = manifest.get("intent", {}).get("elements", {})
    drift = []
    for n in nodes_of(llmflow):
        el = elements.get(n.get("id"))
        if el and int(el.get("expected_version") or 0) != int(n.get("template_version") or 0):
            drift.append(n.get("id"))
    print(f"узлов: {len(nodes_of(llmflow))}, changelog: {len(ids)}, элементов манифеста: {len(elements)}")
    if drift:
        msg = f"расхождение template_version ↔ expected_version: {len(drift)} (например {drift[:5]}); лечится: llmflow.py sync --issue N"
        if getattr(_args, "strict", False):
            errors.append(msg)  # #591: в CI дрейф версий — ошибка
        else:
            print(f"! {msg}")
    res = validate_with_editor(llmflow)
    if res is None:
        print("! редактор llm-flow не найден — проверка моделью редактора пропущена")
    else:
        invalid, incomplete = res
        print(f"валидатор редактора: invalid {len(invalid)}, incomplete {len(incomplete)}")
        for i in incomplete[:5]:
            print(f"! incomplete {i.code} [{i.element_id}]: {i.message}")
        for i in invalid:
            errors.append(f"invalid {i.code} [{i.element_id}]: {i.message}")
    for e in errors:
        print(f"ОШИБКА: {e}")
    sys.exit(1 if errors else 0)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)

    s = sub.add_parser("list")
    s.add_argument("--grep")
    s.add_argument("--limit", type=int, default=60)
    s.set_defaults(fn=cmd_list)

    s = sub.add_parser("show")
    s.add_argument("--node", required=True)
    s.set_defaults(fn=cmd_show)

    s = sub.add_parser("note")
    s.add_argument("--node", required=True)
    s.add_argument("--issue", required=True)
    s.add_argument("--kind", required=True, choices=["feat", "fix", "refactor", "docs", "chore"])
    s.add_argument("--text", required=True, help="короткая запись в changelog")
    s.add_argument("--notes", help="дополнение к заметкам узла (по умолчанию — текст из --text)")
    s.add_argument("--slug", help="суффикс id changelog (по умолчанию — kind)")
    s.add_argument("--replace", action="store_true", help="заменить заметки узла целиком (--notes), а не дописать")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_note)

    s = sub.add_parser("dedupe-changelog")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_dedupe_changelog)

    s = sub.add_parser("check")
    s.add_argument("--strict", action="store_true", help="дрейф версий — ошибка (CI)")
    s.set_defaults(fn=cmd_check)

    kinds = ["feat", "fix", "refactor", "docs", "chore"]
    s = sub.add_parser("add-node")
    s.add_argument("--id", required=True, help="arch_<тип>_<имя>")
    s.add_argument("--type", required=True)
    s.add_argument("--label", required=True)
    s.add_argument("--notes", required=True)
    s.add_argument("--desc")
    s.add_argument("--diagram", default="arch_main")
    s.add_argument("--group", help="существующая группа (grp_…)")
    s.add_argument("--x", type=float)
    s.add_argument("--y", type=float)
    s.add_argument("--issue", required=True)
    s.add_argument("--kind", required=True, choices=kinds)
    s.add_argument("--text", required=True, help="запись в changelog")
    s.add_argument("--slug")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_add_node)

    s = sub.add_parser("add-edge")
    s.add_argument("--from", dest="source", required=True)
    s.add_argument("--to", dest="target", required=True)
    s.add_argument("--type", required=True)
    s.add_argument("--label")
    s.add_argument("--seq")
    s.add_argument("--id")
    s.add_argument("--diagram", default="arch_main")
    s.add_argument("--issue", required=True)
    s.add_argument("--kind", default="feat", choices=kinds)
    s.add_argument("--text")
    s.add_argument("--slug")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_add_edge)

    s = sub.add_parser("edit-edge")
    s.add_argument("--id", required=True)
    s.add_argument("--type")
    s.add_argument("--label")
    s.add_argument("--seq")
    s.add_argument("--diagram", default="arch_main")
    s.add_argument("--issue", required=True)
    s.add_argument("--kind", default="fix", choices=kinds)
    s.add_argument("--text")
    s.add_argument("--slug")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_edit_edge)

    s = sub.add_parser("add-group")
    s.add_argument("--label", required=True)
    s.add_argument("--members", required=True, nargs="+")
    s.add_argument("--microservice", action="store_true")
    s.add_argument("--id")
    s.add_argument("--color")
    s.add_argument("--diagram", default="arch_main")
    s.add_argument("--issue", required=True)
    s.add_argument("--kind", default="feat", choices=kinds)
    s.add_argument("--text")
    s.add_argument("--slug")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_add_group)

    s = sub.add_parser("sync")
    s.add_argument("--issue", required=True)
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_sync)

    args = p.parse_args()
    args.fn(args)


if __name__ == "__main__":
    main()
