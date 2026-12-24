#!/usr/bin/env bash
# PreToolUse(Edit|Write): не давать ломать то, что править нельзя. exit 2 = блок.
inp=$(cat)
f=$(echo "$inp" | python3 -c 'import sys,json;print(json.load(sys.stdin).get("tool_input",{}).get("file_path",""))' 2>/dev/null) || exit 0
root="${CLAUDE_PROJECT_DIR:-$PWD}"
rel="${f#$root/}"
deny() { echo "ЗАБЛОКИРОВАНО хуком guard-edit: $1" >&2; exit 2; }

case "$f" in
  */spiritus-merger/*|*/.harness/merge/*) deny "состояние мёржера (#474) правит только scripts/harness/run-merger.sh." ;;
esac
case "$rel" in
  spiritus.llmflow|sync.manifest.json|*/spiritus.llmflow|*/sync.manifest.json)
    deny "llmflow/manifest правятся только CLI: python3 scripts/harness/llmflow.py note|list|show|check (см. .claude/rules/llmflow.md)." ;;
  *spiritus-app/src/main/resources/db/migration/*.sql)
    # tracked-ли файл — смотрим из каталога самого файла (он может лежать в worktree)
    if [ -e "$f" ] && git -C "$(dirname "$f")" ls-files --error-unmatch "$f" >/dev/null 2>&1; then
      deny "существующие миграции Flyway не правим — создайте новую V<дата>_<n>__<имя>.sql."
    fi ;;
  *spiritus-android/app/src/main/*.kt)
    if echo "$inp" | python3 -c 'import sys,json;d=json.load(sys.stdin).get("tool_input",{});t=(d.get("content") or "")+(d.get("new_string") or "");sys.exit(0 if "androidx.compose" in t else 1)' 2>/dev/null; then
      deny "Jetpack Compose удалён (#253). Новый UI — на View и ките ui/kit (.claude/rules/android.md)."
    fi ;;
esac
exit 0
