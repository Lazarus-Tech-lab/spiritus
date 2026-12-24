#!/usr/bin/env bash
# PreToolUse(Bash): защита процесса. exit 2 = блок, stderr уходит агенту.
# Каталог берём из `cwd` входа хука (и из `cd <путь>` в команде), а не из каталога запуска сессии:
# агент может работать в worktree, а сессия стартовать в основном checkout.
inp=$(cat)
cwd=$(echo "$inp" | python3 -c 'import sys,json;print(json.load(sys.stdin).get("cwd",""))' 2>/dev/null) || exit 0
cmd=$(echo "$inp" | python3 -c 'import sys,json;print(json.load(sys.stdin).get("tool_input",{}).get("command",""))' 2>/dev/null) || exit 0
[ -z "$cwd" ] && cwd="${CLAUDE_PROJECT_DIR:-.}"

deny() { echo "ЗАБЛОКИРОВАНО хуком guard-bash: $1" >&2; exit 2; }

# #474: Gradle — только через общую очередь (одна сборка на все worktree, иначе не хватает памяти).
# Ловим только запуск: gradlew/gradle в позиции команды (начало, после ; & | ( &&) или через sh/bash. Текст в -m "…" не трогаем.
if echo "$cmd" | grep -Eq '(^|[;&|(])[[:space:]]*((sh|bash|exec)[[:space:]]+)?([^[:space:];&|]*/)?gradlew([[:space:]]|$)|(^|[;&|(])[[:space:]]*gradle[[:space:]]'; then
  deny "Gradle напрямую запрещён: bash scripts/harness/gradle.sh <задачи> (общая очередь сборок, #474)."
fi
# #474: мёрж/релиз. merge-pr.sh и release.sh легитимно запускает только shell run-merger.sh (его хук не видит),
# поэтому из ЛЮБОЙ сессии Claude их запуск запрещён; разрешено только чтение (git diff/log/show, cat, grep, sed -n…).
readonly_cmd='^[[:space:]]*(git[[:space:]]+(-C[[:space:]]+[^[:space:]]+[[:space:]]+)?(diff|log|show|blame)|cat|grep|rg|sed[[:space:]]+-n|head|tail|wc|less|ls)[[:space:]]'
if echo "$cmd" | grep -Eq '(merge-pr|release)\.sh|SPIRITUS_MERGER|\.harness/merge/|spiritus-merger/'; then
  echo "$cmd" | grep -Eq "$readonly_cmd" && ! echo "$cmd" | grep -Eq '[;&|<>`]|\$\(|SPIRITUS_MERGER=' \
    || deny "merge-pr.sh/release.sh и их состояние — только через scripts/harness/run-merger.sh (#474)."
fi
# MERGER_BOOTSTRAP (разовый запуск мёржера из worktree для #476) — только из терминала человека, не из сессий Claude.
echo "$cmd" | grep -q 'MERGER_BOOTSTRAP' && deny "MERGER_BOOTSTRAP — только вручную из терминала владельца (#474)."
# run-merger.sh — только сессия владельца/диспетчера, не дочерние сессии задач и ревью (SPIRITUS_HARNESS_CHILD=1).
if [ "${SPIRITUS_HARNESS_CHILD:-}" = "1" ] && echo "$cmd" | grep -Eq 'run-merger\.sh|run-issues\.sh'; then
  echo "$cmd" | grep -Eq "$readonly_cmd" && ! echo "$cmd" | grep -Eq '[;&|]' \
    || deny "дочерней сессии запуск run-merger.sh/run-issues.sh запрещён (#474)."
fi

# Только git/gh-команды нас интересуют
case "$cmd" in *git\ *|*gh\ *) ;; *) exit 0 ;; esac

# Явная смена каталога в самой команде: `cd путь && git commit` или `git -C путь commit`
target=$(echo "$cmd" | sed -nE 's/.*(^|[;&| ])cd +"?([^ ;&|"]+)"?.*/\2/p; s/.*git +-C +"?([^ "]+)"?.*/\1/p' | head -1)
if [ -n "$target" ]; then
  case "$target" in /*) cwd="$target" ;; *) cwd="$cwd/$target" ;; esac
fi
branch=$(git -C "$cwd" rev-parse --abbrev-ref HEAD 2>/dev/null)

echo "$cmd" | grep -Eq -- '--no-verify' && deny "--no-verify запрещён."
echo "$cmd" | grep -Eq 'git +push[^|;&]*(--force|-f( |$))' && deny "force-push запрещён (разрешает только владелец)."
echo "$cmd" | grep -Eq 'git +push[^|;&]* (origin +)?(HEAD:)?(refs/heads/)?(master|main)( |$)' && deny "прямой push в master/main. Только через PR (правило 3 в CLAUDE.md)."
echo "$cmd" | grep -Eq 'gh +pr +merge' && deny "мёрж PR — только с явного разрешения владельца в этом разговоре (master автоматически уезжает на сервер и в приложения)."
if [ "$branch" = "master" ] || [ "$branch" = "main" ]; then
  echo "$cmd" | grep -Eq '(^|[;&| ])git( +-C +[^ ]+)? +(commit|merge|cherry-pick|am)( |$)' && deny "каталог $cwd на ветке $branch. Создайте ветку/worktree: bash scripts/harness/worktree.sh new <issue> <slug>."
fi
exit 0
