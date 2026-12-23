#!/usr/bin/env bash
# SessionStart: короткий статус (stdout попадает в контекст). Без чтения файлов и сборок.
cd "${CLAUDE_PROJECT_DIR:-.}" 2>/dev/null || exit 0
timeout 8 git fetch -q origin master 2>/dev/null
b=$(git rev-parse --abbrev-ref HEAD 2>/dev/null)
behind=$(git rev-list --count HEAD..origin/master 2>/dev/null || echo "?")
ahead=$(git rev-list --count origin/master..HEAD 2>/dev/null || echo "?")
dirty=$(git status --porcelain 2>/dev/null | grep -v '^??' | wc -l)
ver_a=$(git show origin/master:spiritus-android/app/build.gradle.kts 2>/dev/null | sed -n 's/.*versionName = "\(.*\)"/\1/p' | head -1)
echo "[spiritus] ветка: $b | отстаёт от origin/master: $behind, опережает: $ahead | изменённых файлов: $dirty | Android на master: ${ver_a:-?}"
case "$b" in master|main) echo "[spiritus] Вы на $b: коммиты заблокированы. Задача → /feature <issue> или bash scripts/harness/worktree.sh new <issue> <slug>." ;; esac
[ "$behind" != "0" ] && [ "$behind" != "?" ] && echo "[spiritus] Ветка устарела на $behind коммитов: перед работой rebase/merge origin/master — иначе читаете устаревший код и правила."
exit 0
