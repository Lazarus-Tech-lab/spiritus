#!/usr/bin/env python3
"""Тест llmflow.py add-node/add-edge/add-group (#702) на копии spiritus.llmflow.

Проверяет: diff содержит только новые объекты (плюс запятая у прежнего последнего
элемента списка и spec_version), файл открывается Project.from_dict редактора,
check зелёный. Без редактора llm-flow тест пропускается (exit 0), как в CI.
Запуск: python3 -I scripts/harness/test_llmflow.py
"""
import difflib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CLI = HERE / "llmflow.py"

# под другим именем: пакет редактора тоже называется llmflow
_spec = importlib.util.spec_from_file_location("harness_llmflow", CLI)
lf = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(lf)


def run(env, *args, ok=True):
    p = subprocess.run([sys.executable, str(CLI), *args], env=env, capture_output=True, text=True)
    if ok and p.returncode != 0:
        raise AssertionError(f"{args[0]}: код {p.returncode}\n{p.stdout}\n{p.stderr}")
    return p


def removed_added(old: str, new: str):
    rem, add = [], []
    for line in difflib.unified_diff(old.splitlines(), new.splitlines(), lineterm="", n=0):
        if line.startswith(("---", "+++", "@@")):
            continue
        (rem if line.startswith("-") else add).append(line[1:])
    return rem, add


def main():
    ed = lf.load_editor(required=False)
    if ed is None:
        print("SKIP: редактор llm-flow не найден (LLMFLOW_EDITOR / .harness/llm-flow)")
        return 0
    model, _ = ed
    tmp = Path(tempfile.mkdtemp(prefix="llmflow-test-"))
    try:
        lf_copy, mf_copy = tmp / "spiritus.llmflow", tmp / "sync.manifest.json"
        shutil.copy(ROOT / "spiritus.llmflow", lf_copy)
        shutil.copy(ROOT / "sync.manifest.json", mf_copy)
        old_lf, old_mf = lf_copy.read_text(encoding="utf-8"), mf_copy.read_text(encoding="utf-8")
        env = dict(os.environ, SPIRITUS_LLMFLOW=str(lf_copy), SPIRITUS_MANIFEST=str(mf_copy))

        run(env, "add-node", "--id", "arch_svc_t1", "--type", "service", "--label", "T1",
            "--notes", "заметка", "--issue", "0", "--kind", "chore", "--text", "тест T1")
        run(env, "add-node", "--id", "arch_repo_t2", "--type", "repository", "--label", "T2",
            "--notes", "таблица t2", "--x", "100", "--y", "200", "--group", "grp_infra",
            "--issue", "0", "--kind", "chore", "--text", "тест T2")
        run(env, "note", "--node", "arch_repo_t2", "--replace", "--notes", "таблица t2 (уточнено)",
            "--issue", "0", "--kind", "chore", "--text", "тест replace")
        run(env, "add-edge", "--from", "arch_svc_t1", "--to", "arch_repo_t2", "--type", "dependency",
            "--label", "читает", "--issue", "0")
        run(env, "edit-edge", "--id", "arch_e_svc_t1_repo_t2", "--label", "читает и пишет", "--issue", "0")
        run(env, "add-group", "--label", "t-group", "--members", "arch_svc_t1", "arch_repo_t2",
            "--microservice", "--id", "grp_t", "--issue", "0")
        # повтор и неизвестный тип — ошибка, файл не меняется
        before = lf_copy.read_bytes()
        assert run(env, "add-node", "--id", "arch_svc_t1", "--type", "service", "--label", "x", "--notes", "x",
                   "--issue", "0", "--kind", "chore", "--text", "x", ok=False).returncode != 0
        assert run(env, "add-edge", "--from", "arch_svc_t1", "--to", "arch_nope", "--type", "dependency",
                   "--issue", "0", ok=False).returncode != 0
        # валидатор редактора: на статической схеме только dependency
        p = run(env, "add-edge", "--from", "arch_repo_t2", "--to", "arch_svc_t1", "--type", "async",
                "--issue", "0", ok=False)
        assert p.returncode != 0 and "layer_violation" in p.stderr, p.stderr
        assert lf_copy.read_bytes() == before

        new_lf, new_mf = lf_copy.read_text(encoding="utf-8"), mf_copy.read_text(encoding="utf-8")
        rem, add = removed_added(old_lf, new_lf)
        bad = [r for r in rem if r.rstrip() + "," not in add]
        assert not bad, f"в spiritus.llmflow изменены прежние строки: {bad[:5]}"
        rem, add = removed_added(old_mf, new_mf)
        bad = [r for r in rem if r.rstrip() + "," not in add and '"spec_version"' not in r]
        assert not bad, f"в sync.manifest.json изменены прежние строки: {bad[:5]}"

        data, mf = json.loads(new_lf), json.loads(new_mf)
        project = model.Project.from_dict(data)
        diag = project.diagrams[0]
        assert {n.id for n in diag.nodes} >= {"arch_svc_t1", "arch_repo_t2"}
        grp = diag.group("grp_t")
        assert grp and grp.is_microservice and grp.member_ids == ["arch_svc_t1", "arch_repo_t2"]
        assert all(n.group_id == "grp_t" for n in diag.nodes if n.id in ("arch_svc_t1", "arch_repo_t2"))
        assert "arch_repo_t2" not in diag.group("grp_infra").member_ids  # перенос из прежней группы
        assert next(n for n in diag.nodes if n.id == "arch_repo_t2").notes == "таблица t2 (уточнено)"
        assert mf["intent"]["elements"]["arch_repo_t2"]["expected_version"] == 2
        assert any(e.id == "arch_e_svc_t1_repo_t2" and e.label == "читает и пишет" for e in diag.edges)
        assert mf["intent"]["elements"]["arch_svc_t1"]["expected_version"] == 1
        old_sv = json.loads(old_mf)["intent"]["project_info"]["spec_version"]
        assert mf["intent"]["project_info"]["spec_version"] == old_sv + 6
        assert len(data["changelog"]) == len(json.loads(old_lf)["changelog"]) + 6

        p = run(env, "check", "--strict")
        assert "invalid 0" in p.stdout, p.stdout
        print("OK: add-node/add-edge/add-group — только новые объекты, Project.from_dict, check --strict")
        return 0
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
