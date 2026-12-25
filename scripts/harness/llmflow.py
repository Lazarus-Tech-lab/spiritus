#!/usr/bin/env python3
"""Детерминированная правка spiritus.llmflow и sync.manifest.json.

Заменяет «агент пишет одноразовый скрипт на каждую задачу». Сохраняет формат
файла как есть (LF/CRLF), поэтому diff минимальный.

Команды (из корня репозитория):
  list  [--grep TEXT] [--limit N]           — узлы архитектуры: id, label, template_version
  show  --node ID                           — заметки узла, версия в манифесте
  note  --node ID --issue N --kind K --text "…" [--notes "…"] [--slug S] [--dry-run]
                                            — правка узла: заметки, template_version+1,
                                              changelog, expected_version, spec_version+1
  dedupe-changelog [--dry-run]              — повторные id changelog → <id>_2, <id>_3 (записи и версии не меняются)
  check [--strict]                          — парсинг файлов, уникальность changelog,
                                              расхождения версий (предупреждения; с --strict — ошибка, как в CI)
  sync --issue N [--dry-run]                — выровнять expected_version по template_version (+spec_version, changelog)

Правило проекта (CLAUDE.md, правило 1): любое изменение кода отражается в llmflow.
"""
import argparse
import difflib
import json
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
LF_PATH = ROOT / "spiritus.llmflow"
MF_PATH = ROOT / "sync.manifest.json"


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
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_note)

    s = sub.add_parser("dedupe-changelog")
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_dedupe_changelog)

    s = sub.add_parser("check")
    s.add_argument("--strict", action="store_true", help="дрейф версий — ошибка (CI)")
    s.set_defaults(fn=cmd_check)

    s = sub.add_parser("sync")
    s.add_argument("--issue", required=True)
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_sync)

    args = p.parse_args()
    args.fn(args)


if __name__ == "__main__":
    main()
