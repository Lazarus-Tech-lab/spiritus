#!/usr/bin/env bash
# Регистрирует merge-драйвер llmflow (#479) в общем .git/config (действует во всех worktree). Идемпотентно.
# .gitattributes: spiritus.llmflow и sync.manifest.json → merge=llmflow.
# Драйвер: семантическое слияние scripts/harness/llmflow_merge.py; если скрипта в ветке нет или слияние
# невозможно — обычные маркеры конфликта (git merge-file), чтобы конфликт не «исчез» молча.
set -euo pipefail
drv='sh -c '"'"'f=scripts/harness/llmflow_merge.py; if [ -f "$f" ] && python3 -I "$f" "$1" "$2" "$3"; then exit 0; fi; git merge-file -L ours -L base -L theirs "$2" "$1" "$3"'"'"' _ %O %A %B'
cur=$(git config --get merge.llmflow.driver || true)
if [ "$cur" != "$drv" ]; then
  git config merge.llmflow.name "spiritus.llmflow: семантическое слияние (#479)"
  git config merge.llmflow.driver "$drv"
  echo "merge-драйвер llmflow зарегистрирован"
fi
