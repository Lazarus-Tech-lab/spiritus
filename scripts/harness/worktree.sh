#!/usr/bin/env bash
# Рабочие деревья задач. Каждая задача — свой worktree от свежего origin/master.
#   worktree.sh new <issue> <slug> [fix|feature]  — создать ветку и дерево .claude/worktrees/<issue>-<slug>
#   worktree.sh list                               — дерево, ветка, merged/открыто
#   worktree.sh prune                              — показать деревья уже вмёрженных веток (dry-run)
#   worktree.sh prune --yes                        — удалить их (только чистые)
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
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
      if git merge-base --is-ancestor "$b" origin/master 2>/dev/null; then s="merged"; else s="открыто"; fi
      echo "$s  $b  $w"
    done
    ;;
  prune)
    yes=0; [ "${1:-}" = "--yes" ] && yes=1
    git fetch -q origin master || true
    n=0
    while read -r w b; do
      case "$w" in *worktrees*) ;; *) continue ;; esac
      git merge-base --is-ancestor "$b" origin/master 2>/dev/null || continue
      if [ -n "$(git -C "$w" status --porcelain)" ]; then echo "пропуск (есть изменения): $w"; continue; fi
      n=$((n+1))
      if [ $yes -eq 1 ]; then git worktree remove "$w" && echo "удалено: $w ($b)"; else echo "удалил бы: $w ($b)"; fi
    done < <(git worktree list --porcelain | awk '/^worktree /{w=$2} /^branch /{sub("refs/heads/","",$2); print w" "$2}')
    echo "итого: $n"; [ $yes -eq 0 ] && echo "для удаления: worktree.sh prune --yes"
    ;;
  *) echo "команды: new | list | prune"; exit 1 ;;
esac
