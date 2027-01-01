#!/usr/bin/env bash
# Пакетный запуск задач: на каждый issue — свой worktree и своя НОВАЯ сессия `claude -p` (чистый контекст).
# Сессия стартует внутри worktree, поэтому rules/hooks/CLAUDE.md берутся оттуда (харнесс должен быть в master).
#
#   run-issues.sh [опции] <issue> [<issue>…]
#     --parallel N     сколько задач одновременно (по умолчанию 3; Gradle сам встаёт в общую очередь — gradle.sh;
#                      параллелить только задачи в разных файлах/горячих точках)
#     --budget USD     потолок расходов на задачу (по умолчанию 8)
#     --turns N        потолок ходов на задачу (по умолчанию 80)
#     --model M        модель лидера: sonnet|opus|haiku|fable (по умолчанию sonnet); субагенты — по своим frontmatter
#     --dry-run        показать команды, ничего не запускать
# Результат: .harness/logs/run-<issue>.<попытка>.jsonl (живой stream-json), run-<issue>.json (итог = событие result);
# смотреть: bash scripts/harness/status.sh [issue]. PR создаёт сама сессия. Мёрж — только владелец.
set -euo pipefail
ROOT="$(git rev-parse --show-toplevel)"; cd "$ROOT"
PAR=3; BUDGET=8; TURNS=80; MODEL=sonnet; DRY=0; ISSUES=()
while [ $# -gt 0 ]; do
  case "$1" in
    --parallel) PAR="$2"; shift 2 ;;
    --budget) BUDGET="$2"; shift 2 ;;
    --turns) TURNS="$2"; shift 2 ;;
    --model) MODEL="$2"; shift 2 ;;
    --dry-run) DRY=1; shift ;;
    [0-9]*) ISSUES+=("$1"); shift ;;
    *) echo "неизвестный аргумент: $1"; exit 1 ;;
  esac
done
[ ${#ISSUES[@]} -gt 0 ] || { sed -n '2,14p' "$0"; exit 1; }
mkdir -p .harness/logs

# Массивом: строкой без кавычек правила с пробелами ('Bash(git push*)') дробились на слова и не действовали (#474)
ALLOWED=(
  'Bash(git add*)'
  'Bash(git commit*)'
  'Bash(git push*)'
  'Bash(git status*)'
  'Bash(git diff*)'
  'Bash(git log*)'
  'Bash(git fetch*)'
  'Bash(git rebase origin/master)'
  'Bash(git merge origin/master*)'
  'Bash(git merge --abort)'
  'Bash(gh pr create*)'
  'Bash(gh pr view*)'
  'Bash(gh issue view*)'
  'Bash(gh issue comment*)'
  'Bash(bash scripts/harness/*)'
  'Bash(python3 scripts/harness/*)'
  'Bash(mvn *)'
  'Bash(npm *)'
  'Bash(grep *)'
  'Bash(ls *)'
  'Bash(git switch*)'
  'Bash(git show*)'
  'Bash(git ls-files*)'
  'Bash(git merge-base*)'
  'Bash(git rev-parse*)'
  'Bash(git branch*)'
  'Bash(git stash*)'
  'Bash(gh pr list*)'
  'Bash(gh pr checks*)'
  'Bash(jq *)'
  'Bash(cat *)'
  'Bash(head *)'
  'Bash(tail *)'
  'Bash(wc *)'
  'Bash(find *)'
  'Bash(sed -n*)'
  'Bash(mkdir -p .harness*)'
  'Bash(python3 *)'
)

run_one() {
  local n="$1" kind="feature" wt
  gh issue view "$n" --json labels --jq '.labels[].name' 2>/dev/null | grep -qix 'bug' && kind="fix"
  wt=".claude/worktrees/$n-task"
  if [ $DRY -eq 1 ]; then
    echo "[$n] worktree: bash scripts/harness/worktree.sh new $n task $kind"
    echo "[$n] запуск: (cd $wt && claude -p '<prompt feature #$n>' --model $MODEL --permission-mode acceptEdits --max-turns $TURNS --max-budget-usd $BUDGET --output-format json --allowedTools …)"
    return 0
  fi
  [ -d "$wt" ] || bash scripts/harness/worktree.sh new "$n" task "$kind" >/dev/null
  local prompt="Выполни задачу GitHub issue #$n по проектному скиллу feature (вызови Skill feature с аргументом $n). Ты уже в worktree задачи на ветке от свежего origin/master — новый worktree не создавай. Доведи до PR с Closes #$n, не мёржи. Если нужен ответ владельца — остановись и напиши вопрос последней строкой «ВОПРОС: …». После PR — автомёрж по шагу 6 скилла feature (bash scripts/harness/automerge.sh <PR>). Про разрешения: ты в корне worktree — не делай cd, не используй абсолютные пути и цепочки через && ; | — запускай «bash scripts/harness/gate.sh», «python3 scripts/harness/llmflow.py …», «git add …», «git commit …», «git push -u origin <ветка>», «gh pr create …», «bash scripts/harness/automerge.sh <PR>» отдельными командами; Gradle — только «bash scripts/harness/gradle.sh <задачи>» (общая очередь сборок), иначе команда не пройдёт allowlist. Субагентов запускай ТОЛЬКО на переднем плане (run_in_background не использовать) и дожидайся результата в том же ходе: сессия завершается, не дожидаясь фоновых. Правки файлов — инструментами Edit/Write, а не скриптами в Bash."
  # #718: каждая попытка — свой jsonl (живой лог), ничего не перезаписывается; status.sh читает их
  local att; att=$(( $({ ls .harness/logs/run-"$n".*.jsonl 2>/dev/null || true; } | wc -l) + 1 ))
  local jl=".harness/logs/run-$n.$att.jsonl"
  ( cd "$wt" && SPIRITUS_HARNESS_CHILD=1 claude -p "$prompt" --model "$MODEL" --permission-mode acceptEdits \
      --max-turns "$TURNS" --max-budget-usd "$BUDGET" --output-format stream-json --verbose \
      --allowedTools "${ALLOWED[@]}" ) > "$jl" 2> ".harness/logs/run-$n.$att.err" \
    && echo "✔ #$n — лог попытки $att: $jl" || echo "✘ #$n — см. .harness/logs/run-$n.$att.err"
  # совместимость: итог (последнее событие result) — как раньше в run-<N>.json
  grep '"type":"result"' "$jl" 2>/dev/null | tail -n 1 > ".harness/logs/run-$n.json" || true
  # #513: страховка — если PR влит, а automerge не успел убрать дерево, удаляем его (finish сам проверяет merged/чистоту)
  local br; br=$(git -C "$wt" rev-parse --abbrev-ref HEAD 2>/dev/null || true)
  # #616: finish не должен ронять итог (и не зависит от cwd — дерево могло исчезнуть)
  if [ -n "$br" ]; then bash "$ROOT/scripts/harness/worktree.sh" finish "$br" || true; fi
  return 0
}

running=0
for n in "${ISSUES[@]}"; do
  run_one "$n" &
  running=$((running+1))
  if [ $running -ge $PAR ]; then wait -n || true; running=$((running-1)); fi
done
wait
