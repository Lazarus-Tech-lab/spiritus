#!/usr/bin/env bash
# Мёржер PR (#474): принимает (вливает в master) или разворачивает PR без владельца.
# Детерминированная часть — здесь, в shell (формальные проверки, обновление ветки, ожидание CI, мёрж, релиз);
# решение по диффу — агент merger (.claude/agents/merger.md) в отдельной read-only сессии `claude -p` на каждый PR.
#
#   run-merger.sh [--budget USD] [--model M] <PR> [<PR>…]   (бюджет ревью одного PR по умолчанию 3 USD, opus)
#   run-merger.sh [--budget USD] [--model M] open          — все открытые PR feature/*|fix/* без needs-work
# PR идут по порядку: каждый следующий проверяется уже поверх влитых предыдущих.
# После хотя бы одного мёржа — release.sh (версии затронутых слоёв, правило 2).
# Итог: stdout + .harness/logs/merger-<время>.log; ревью — .harness/logs/merger-review-<PR>.json.
set -uo pipefail
ROOT="$(git rev-parse --show-toplevel)"; cd "$ROOT"
BUDGET=3; MODEL=opus; PRS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --budget) BUDGET="$2"; shift 2 ;;
    --model) MODEL="$2"; shift 2 ;;
    open) mapfile -t PRS < <(gh pr list --base master --state open --json number,headRefName,labels,isDraft \
            --jq '.[] | select(.isDraft|not) | select(.headRefName|test("^(feature|fix)/")) | select([.labels[].name]|index("needs-work")|not) | .number' | sort -n); shift ;;
    [0-9]*) PRS+=("$1"); shift ;;
    *) echo "неизвестный аргумент: $1"; exit 1 ;;
  esac
done
[ ${#PRS[@]} -gt 0 ] || { echo "нет PR для мёржера"; exit 0; }
mkdir -p .harness/logs
LOG=".harness/logs/merger-$(date +%Y%m%d-%H%M%S).log"
exec > >(tee -a "$LOG") 2>&1
export SPIRITUS_MERGER=1   # только для скриптов этого shell; сессии ревью запускаются БЕЗ него

# Основной checkout на master — подтянуть, чтобы скрипты/хуки/агенты были свежими
git fetch -q origin master
[ "$(git rev-parse --abbrev-ref HEAD)" = master ] && git merge -q --ff-only origin/master 2>/dev/null || true

RO=(
  'Bash(gh pr view*)'
  'Bash(gh pr diff*)'
  'Bash(gh issue view*)'
  'Bash(git -C * diff*)'
  'Bash(git -C * log*)'
  'Bash(git -C * show*)'
  'Bash(git diff*)'
  'Bash(git log*)'
  'Bash(git show*)'
  'Bash(cd * && python3 scripts/harness/llmflow.py check*)'
  'Bash(grep *)'
  'Bash(cat *)'
  'Bash(head *)'
  'Bash(tail *)'
  'Bash(sed -n*)'
  'Bash(jq *)'
  'Bash(wc *)'
  'Bash(ls *)'
  'Read'
  'Grep'
  'Glob'
)
merged=0; report=()

review() { # review <PR> <worktree> → stdout: результат агента
  local pr="$1" wt="$2" out=".harness/logs/merger-review-$1.json"
  env -u SPIRITUS_MERGER claude -p "Ты агент merger: прочитай .claude/agents/merger.md и выполняй его. PR #$pr, проверенная голова (уже обновлена с origin/master, CI зелёный) — в worktree $wt." \
    --model "$MODEL" --permission-mode default --max-turns 60 --max-budget-usd "$BUDGET" --output-format json \
    --allowedTools "${RO[@]}" --disallowedTools Edit Write NotebookEdit > "$out" 2> "${out%.json}.err"
  jq -r '.result // empty' "$out" 2>/dev/null
}

for pr in "${PRS[@]}"; do
  echo "=== PR #$pr"
  for attempt in 1 2; do
    out=$(bash scripts/harness/merge-pr.sh check "$pr"); rc=$?
    echo "$out" | tail -3
    if [ $rc -ne 0 ]; then
      reason=$(echo "$out" | grep '^ПРИЧИНА:' | tail -1 | sed 's/^ПРИЧИНА: //')
      bash scripts/harness/merge-pr.sh reject "$pr" "Формальная проверка: ${reason:-см. лог мёржера}" >/dev/null
      report+=("РАЗВЁРНУТО: #$pr — $reason"); break
    fi
    wt=$(echo "$out" | sed -n 's/^worktree: //p')
    res=$(review "$pr" "$wt")
    verdict=$(echo "$res" | grep -oE 'ВЕРДИКТ: *(PASS|FIX|BLOCK)' | head -1 | grep -oE 'PASS|FIX|BLOCK')
    if [ "$verdict" != "PASS" ]; then
      [ -n "$res" ] || res="ревью не завершилось (см. .harness/logs/merger-review-$pr.err) — PR не влит"
      bash scripts/harness/merge-pr.sh reject "$pr" "$res" >/dev/null
      report+=("РАЗВЁРНУТО: #$pr — ${verdict:-нет вердикта}: $(echo "$res" | grep -m1 -iE '^Блокеры' | cut -c1-200)"); break
    fi
    m=$(bash scripts/harness/merge-pr.sh merge "$pr"); mrc=$?; echo "$m"
    if [ $mrc -eq 0 ]; then
      merged=$((merged+1))
      report+=("ВЛИТО: #$pr — $(echo "$res" | grep -m1 -iE '^Не проверено' | cut -c1-200)"); break
    fi
    [ $attempt -eq 2 ] && report+=("НЕ ВЛИТО: #$pr — $(echo "$m" | tail -1)")
  done
done

if [ $merged -gt 0 ]; then
  echo "=== релиз"; r=$(bash scripts/harness/release.sh); echo "$r"
  report+=("РЕЛИЗ: $(echo "$r" | grep -E '^(release:|релиз|ПРИЧИНА)' | head -2 | tr '\n' ' ')")
fi
echo "=== ИТОГ"; printf '%s\n' "${report[@]}"
