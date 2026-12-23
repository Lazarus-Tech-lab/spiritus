#!/usr/bin/env bash
# Stop: код менялся, а llmflow — нет → один раз вернуть агента (правило 1 CLAUDE.md).
# Состояние смотрим в `cwd` сессии (worktree задачи), скрипт определения слоёв берём из того же дерева,
# а если его там ещё нет (харнесс не вмёржен) — из каталога запуска.
inp=$(cat)
read -r active cwd < <(echo "$inp" | python3 -c '
import sys,json
d=json.load(sys.stdin);print(d.get("stop_hook_active",False),d.get("cwd",""))' 2>/dev/null)
[ "$active" = "True" ] && exit 0   # защита от цикла
[ -z "$cwd" ] && cwd="${CLAUDE_PROJECT_DIR:-.}"
cd "$cwd" 2>/dev/null || exit 0
branch=$(git rev-parse --abbrev-ref HEAD 2>/dev/null)
case "$branch" in master|main|HEAD|"") exit 0 ;; esac
script="scripts/harness/changed-scope.sh"
[ -f "$script" ] || script="${CLAUDE_PROJECT_DIR:-.}/scripts/harness/changed-scope.sh"
scope=$(bash "$script" 2>/dev/null) || exit 0
echo "$scope" | grep -q '^code_changed=1' || exit 0
echo "$scope" | grep -q '^llmflow_changed=1' && exit 0
echo "$scope" | grep -Eq '^layer=(android|backend|web|notification|media)' || exit 0
{
  echo "Код изменён, а spiritus.llmflow — нет (правило 1 в CLAUDE.md)."
  echo "Сделайте: python3 scripts/harness/llmflow.py list --grep <слово> → note --node <id> --issue <N> --kind <feat|fix|…> --text \"…\"."
  echo "Если изменение не затрагивает архитектурную модель (чистый UI-твик/тест) — скажите об этом явно одной фразой и завершайте."
} >&2
exit 2
