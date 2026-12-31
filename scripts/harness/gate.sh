#!/usr/bin/env bash
# Гейты качества. Логи — в .harness/logs/<гейт>.log, в вывод — только итог и хвост при падении
# (экономия токенов: не читать полные логи сборок).
#
#   gate.sh                 — авто: по затронутым слоям (changed-scope.sh)
#   gate.sh all             — все гейты
#   gate.sh android web …   — перечисленные: backend notification media botapi android web llmflow
#   gate.sh --dry-run …     — только показать, что запустится
set -uo pipefail
cd "$(git rev-parse --show-toplevel)"
mkdir -p .harness/logs
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

DRY=0; GATES=()
for a in "$@"; do
  case "$a" in
    --dry-run) DRY=1 ;;
    all) GATES=(backend notification media botapi android web llmflow llmflow-required) ;;
    *) GATES+=("$a") ;;
  esac
done

if [ ${#GATES[@]} -eq 0 ]; then
  scope=$(bash scripts/harness/changed-scope.sh)
  echo "$scope" | grep -q '^layer=backend' && GATES+=(backend)
  echo "$scope" | grep -q '^layer=notification' && GATES+=(notification)
  echo "$scope" | grep -q '^layer=media' && GATES+=(media)
  echo "$scope" | grep -q '^layer=botapi' && GATES+=(botapi)
  echo "$scope" | grep -q '^layer=android' && GATES+=(android)
  echo "$scope" | grep -q '^layer=web' && GATES+=(web)
  echo "$scope" | grep -q '^llmflow_changed=1' && GATES+=(llmflow)
  # код продукта менялся, а llmflow нет — красный гейт с подсказкой узла (#560)
  if echo "$scope" | grep -q '^llmflow_required=1' && echo "$scope" | grep -q '^llmflow_changed=0'; then GATES+=(llmflow-required); fi
  if [ ${#GATES[@]} -eq 0 ]; then echo "gate: затронутых слоёв с гейтами нет"; exit 0; fi
fi

cmd_for() {
  case "$1" in
    backend)      echo "mvn -B -ntp -q -pl spiritus-app -am test" ;;
    notification) echo "mvn -B -ntp -q -pl spiritus-notification -am test" ;;
    media)        echo "mvn -B -ntp -q -pl spiritus-media -am test" ;;
    botapi)       echo "mvn -B -ntp -q -pl spiritus-bot-api -am test" ;;
    android)      echo "bash scripts/harness/gradle.sh --no-daemon -q testDebugUnitTest assembleDebug" ;;  # очередь Gradle (#474)
    web)          echo "cd spiritus-web && { [ -d node_modules ] || npm ci --silent; } && npm test --silent && npm run build --silent" ;;
    llmflow)      echo "python3 scripts/harness/llmflow.py check" ;;
    llmflow-required) echo "bash scripts/harness/llmflow-required.sh" ;;
    *) return 1 ;;
  esac
}

fail=0
for g in "${GATES[@]}"; do
  c=$(cmd_for "$g") || { echo "✘ $g — неизвестный гейт"; fail=1; continue; }
  if [ $DRY -eq 1 ]; then echo "[$g] $c"; continue; fi
  log=".harness/logs/$g.log"; t0=$(date +%s)
  if bash -c "$c" >"$log" 2>&1; then
    echo "✔ $g ($(( $(date +%s) - t0 ))с)"
  else
    echo "✘ $g ($(( $(date +%s) - t0 ))с) — полный лог: $log"
    grep -E "FAILED|FAILURE|ERROR|error:|Tests run:.*(Failures: [1-9]|Errors: [1-9])|e: " "$log" | head -15
    echo "… хвост:"; tail -n 8 "$log"
    fail=1
  fi
done
exit $fail
