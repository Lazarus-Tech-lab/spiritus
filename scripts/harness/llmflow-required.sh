#!/usr/bin/env bash
# Гейт: код продукта изменён, а spiritus.llmflow — нет (правило 1 CLAUDE.md, #560).
scope=$(bash scripts/harness/changed-scope.sh "$@")
if echo "$scope" | grep -q '^llmflow_required=1' && echo "$scope" | grep -q '^llmflow_changed=0'; then
  echo "Менялся код, но spiritus.llmflow не менялся относительно origin/master."
  echo "Добавьте запись: python3 scripts/harness/llmflow.py note --node <id> --issue <N> --kind feat|fix|refactor|docs --text \"…\""
  echo "Подходящий узел:"; echo "$scope" | sed -n 's/^llmflow_hint=/  - /p'
  echo "Android и веб → arch_client (таблица — .claude/rules/llmflow.md). «Нет подходящего узла» для клиентов не бывает."
  exit 1
fi
echo "ok"
