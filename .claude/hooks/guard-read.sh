#!/usr/bin/env bash
# PreToolUse(Read): экономия токенов. Большие файлы — только кусками; мусорные каталоги — никогда.
inp=$(cat)
f=$(echo "$inp" | python3 -c 'import sys,json;print(json.load(sys.stdin).get("tool_input",{}).get("file_path",""))' 2>/dev/null) || exit 0
lim=$(echo "$inp" | python3 -c 'import sys,json;d=json.load(sys.stdin).get("tool_input",{});print("1" if d.get("limit") or d.get("offset") or d.get("pages") else "")' 2>/dev/null)
deny() { echo "ЗАБЛОКИРОВАНО хуком guard-read (экономия токенов): $1" >&2; exit 2; }

case "$f" in
  */node_modules/*|*/target/*|*/build/*|*/.gradle/*|*/.harness/logs/*|*/dist/*)
    deny "артефакты сборки не читаем. Для логов — grep по ошибкам: grep -nE 'FAILED|error:' <файл> | head." ;;
  */spiritus.json)
    deny "дамп ~850 КБ. Используйте jq/grep." ;;
  */spiritus.llmflow|*/sync.manifest.json)
    [ -z "$lim" ] && deny "файл ~600 КБ. Используйте: python3 scripts/harness/llmflow.py list|show, либо Read с offset/limit." ;;
  */spiritus.md|*/REQUIREMENTS.md|*/docs/ROADMAP.md|*/docs/JOURNAL.md|*/docs/FEATURES.md|*/docs/REVIEW.md|*/docs/TEAM.md)
    [ -z "$lim" ] && deny "большой документ. Найдите нужное через grep -n, затем Read с offset/limit." ;;
esac
exit 0
