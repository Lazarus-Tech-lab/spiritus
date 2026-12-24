#!/usr/bin/env bash
# Рабочие деревья задач. Каждая задача — свой worktree от свежего origin/master.
#   worktree.sh new <issue> <slug> [fix|feature]  — создать ветку и дерево .claude/worktrees/<issue>-<slug>
#   worktree.sh list                               — дерево, ветка, merged/открыто
#   worktree.sh prune                              — показать деревья уже вмёрженных веток (dry-run)
#   worktree.sh prune --yes                        — удалить их (только чистые) и их локальные ветки
#   worktree.sh finish <ветка>                     — удалить дерево и локальную ветку, если PR влит/ветка в master (#513)
# Вмёрженной считается ветка: предок origin/master (в т.ч. пустая) ИЛИ её PR в состоянии MERGED (squash/повторные мёржи).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

is_pr_merged() {  # $1 — ветка: вершина совпадает с головой влитого PR (повторно использованное имя ветки не в счёт)
  local tip; tip=$(git rev-parse "$1" 2>/dev/null) || return 1
  gh pr list --head "$1" --state merged --json headRefOid --jq '.[].headRefOid' 2>/dev/null | grep -qx "$tip"
}
is_merged() {  # $1 — ветка
  git merge-base --is-ancestor "$1" origin/master 2>/dev/null && return 0
  is_pr_merged "$1"
}
is_clean() {  # $1 — дерево; .harness/ в .gitignore, поэтому неотслеживаемые сборки не мешают
  [ -z "$(git -C "$1" status --porcelain)" ]
}
remove_wt() {  # $1 — дерево, $2 — ветка
  if git worktree remove --force "$1"; then
    git branch -D "$2" >/dev/null 2>&1 || true
    echo "удалено: $1 ($2)"
  else
    echo "не удалось удалить: $1"
  fi
}
cmd="${1:-list}"; shift || true

case "$cmd" in
  new)
    issue="${1:?номер issue}"; slug="${2:?slug латиницей}"; kind="${3:-feature}"
    [[ "$issue" =~ ^[0-9]+$ ]] || { echo "issue должен быть числом"; exit 1; }
    [[ "$kind" == feature || "$kind" == fix ]] || { echo "тип: feature|fix"; exit 1; }
    git fetch -q origin master
    branch="$kind/$issue-$slug"; dir=".claude/worktrees/$issue-$slug"
    git worktree add -b "$branch" "$dir" origin/master >/dev/null
    bash "$dir/scripts/harness/setup-merge-drivers.sh" >/dev/null 2>&1 || true   # #479
    echo "ветка: $branch"; echo "дерево: $(pwd)/$dir"
    ;;
  list)
    git fetch -q origin master || true
    git worktree list --porcelain | awk '/^worktree /{w=$2} /^branch /{sub("refs/heads/","",$2); print w" "$2}' | while read -r w b; do
      case "$w" in *worktrees*) ;; *) continue ;; esac
      if is_merged "$b"; then s="merged"; else s="открыто"; fi
      echo "$s  $b  $w"
    done
    ;;
  prune)
    yes=0; [ "${1:-}" = "--yes" ] && yes=1
    git fetch -q origin master || true
    n=0
    while read -r w b; do
      case "$w" in *worktrees*) ;; *) continue ;; esac
      is_merged "$b" || continue
      if ! is_clean "$w"; then echo "пропуск (есть изменения): $w"; continue; fi
      n=$((n+1))
      if [ $yes -eq 1 ]; then remove_wt "$w" "$b"; else echo "удалил бы: $w ($b)"; fi
    done < <(git worktree list --porcelain | awk '/^worktree /{w=$2} /^branch /{sub("refs/heads/","",$2); print w" "$2}')
    echo "итого: $n"; [ $yes -eq 0 ] && echo "для удаления: worktree.sh prune --yes"
    ;;
  finish)
    br="${1:?ветка}"
    git fetch -q origin master || true
    w=$(git worktree list --porcelain | awk -v b="refs/heads/$br" '/^worktree /{w=$2} $1=="branch" && $2==b {print w}')
    [ -n "$w" ] || { echo "дерево ветки $br не найдено"; exit 0; }
    case "$w" in *worktrees*) ;; *) echo "не трогаю основное дерево: $w"; exit 0 ;; esac
    # строго по PR: пустая/старая ветка без влитого PR с её вершиной — не трогаем (там может быть работа)
    is_pr_merged "$br" || { echo "не удаляю: PR ветки $br не влит"; exit 0; }
    is_clean "$w" || { echo "не удаляю (есть изменения): $w"; exit 0; }
    remove_wt "$w" "$br"
    ;;
  *) echo "команды: new | list | prune | finish"; exit 1 ;;
esac
