#!/usr/bin/env bash
# Какие слои репозитория затронуты: коммиты ветки против origin/master + рабочее дерево.
# Вывод: строки `layer=<имя>` и `code_changed=0|1`, `llmflow_changed=0|1`.
# Использование: scripts/harness/changed-scope.sh [база, по умолчанию origin/master]
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
BASE="${1:-origin/master}"
git rev-parse --verify -q "$BASE" >/dev/null || BASE="master"

files=$( { git diff --name-only "$BASE"...HEAD 2>/dev/null || true
           git diff --name-only 2>/dev/null || true
           git diff --name-only --cached 2>/dev/null || true
           git ls-files --others --exclude-standard 2>/dev/null || true; } | sort -u)

declare -A L=()
code=0; llm=0
while IFS= read -r f; do
  [ -z "$f" ] && continue
  case "$f" in
    spiritus-android/*) L[android]=1; code=1 ;;
    spiritus-notification/*) L[notification]=1; L[backend]=1; code=1 ;;
    spiritus-media/*) L[media]=1; L[backend]=1; code=1 ;;
    spiritus-app/src/main/resources/db/migration/*) L[migrations]=1; L[backend]=1; code=1 ;;
    spiritus-app/*|pom.xml) L[backend]=1; code=1 ;;
    spiritus-web/*) L[web]=1; code=1 ;;
    spiritus.llmflow|sync.manifest.json|scripts/llmflow/*) L[llmflow]=1; llm=1 ;;
    nginx/*|docker-compose*|.github/*|scripts/*|Dockerfile*) L[infra]=1; code=1 ;;
    postman/*) L[postman]=1 ;;
    spiritus.md) L[spec]=1 ;;
    docs/*|*.md|.claude/*) L[docs]=1 ;;
    *) L[other]=1 ;;
  esac
done <<< "$files"

for k in "${!L[@]}"; do echo "layer=$k"; done | sort
echo "code_changed=$code"
echo "llmflow_changed=$llm"
