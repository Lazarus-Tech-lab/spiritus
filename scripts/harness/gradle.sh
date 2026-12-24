#!/usr/bin/env bash
# Единственный путь запуска Gradle для агентов (#474): общая очередь на ВСЕ worktree.
# Gradle ест 2–3 ГБ, на ноутбуке 9 ГБ — одновременно идёт одна сборка, остальные ждут.
# Прочие работы (бэк, веб, ревью) идут параллельно; в очередь встаёт только Gradle.
#
#   bash scripts/harness/gradle.sh <аргументы gradlew>     (из любого каталога worktree)
#   пример: bash scripts/harness/gradle.sh -q :app:compileDebugKotlin
set -euo pipefail
top="$(git rev-parse --show-toplevel)"
lock="$(git rev-parse --path-format=absolute --git-common-dir)/spiritus-gradle.lock"
cd "$top/spiritus-android"
if ! flock -n "$lock" true 2>/dev/null; then
  echo "gradle.sh: идёт сборка другой задачи — жду очереди…" >&2
fi
# -o: дочерние процессы (демон Gradle) не наследуют дескриптор блокировки, иначе очередь зависнет навсегда.
exec flock -o "$lock" ./gradlew "$@"
