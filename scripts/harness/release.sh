#!/usr/bin/env bash
# Релиз после пачки мёржей (#474, правило 2 CLAUDE.md): поднимает версии ТОЛЬКО затронутых слоёв
# отдельным PR `chore/release-*` с коммитом «release: …» и вливает его через merge-pr.sh (CI должен быть зелёным).
# Только в сессии merger (SPIRITUS_MERGER=1).
#
#   release.sh            — посчитать и выпустить
#   release.sh --dry-run  — только показать, что поднимется
#
# Правило подъёма: в диапазоне с прошлого подъёма есть feat/feature-ветка → minor, иначе patch.
# Бэкенд: pom.xml (корень + 3 модуля) + Postman. Android: versionCode +1, versionName.
set -uo pipefail
[ "${SPIRITUS_MERGER:-}" = "1" ] || { echo "ПРИЧИНА: release.sh — только в сессии merger"; exit 1; }
ROOT="$(git rev-parse --show-toplevel)"; cd "$ROOT"
DRY=0; [ "${1:-}" = "--dry-run" ] && DRY=1
git fetch -q origin master || { echo "ПРИЧИНА: fetch"; exit 1; }
M=origin/master

bump() { # bump <x.y.z> <minor|patch>
  IFS=. read -r a b c <<<"$1"
  if [ "$2" = minor ]; then echo "$a.$((b+1)).0"; else echo "$a.$b.$((c+1))"; fi
}
kind_for() { # kind_for <from-commit> <пути…>
  local from="$1"; shift
  git log "$from..$M" --format=%s -- "$@" | grep -Eq '^feat|from [^ ]+/feature/' && echo minor || echo patch
}

be_from=$(git log -1 --format=%H -G'<version>1\.' "$M" -- pom.xml)
[ -n "$be_from" ] || { echo "ПРИЧИНА: не найден прошлый подъём версии бэка"; exit 1; }
be_changed=$(git diff --name-only "$be_from" "$M" -- spiritus-app spiritus-notification spiritus-media pom.xml | grep -v '^pom.xml$' | head -1)
an_from=$(git log -1 --format=%H -G'versionCode' "$M" -- spiritus-android/app/build.gradle.kts)
[ -n "$an_from" ] || { echo "ПРИЧИНА: не найден прошлый подъём версии Android"; exit 1; }
an_changed=$(git diff --name-only "$an_from" "$M" -- spiritus-android | head -1)

be_old=$(git show "$M:pom.xml" | grep -m1 -oP '(?<=<artifactId>spiritus-parent</artifactId>)\s*<version>\K[0-9.]+' || true)
[ -n "$be_old" ] || be_old=$(git show "$M:pom.xml" | sed -n '12p' | grep -oE '[0-9]+\.[0-9]+\.[0-9]+')
an_old=$(git show "$M:spiritus-android/app/build.gradle.kts" | grep -oP 'versionName = "\K[0-9.]+')
an_code=$(git show "$M:spiritus-android/app/build.gradle.kts" | grep -oP 'versionCode = \K[0-9]+')

parts=()
[ -n "$be_changed" ] && { be_new=$(bump "$be_old" "$(kind_for "$be_from" spiritus-app spiritus-notification spiritus-media)"); parts+=("backend $be_new"); }
[ -n "$an_changed" ] && { an_new=$(bump "$an_old" "$(kind_for "$an_from" spiritus-android)"); parts+=("Android $an_new"); }
[ ${#parts[@]} -gt 0 ] || { echo "релиз не нужен: версии актуальны"; exit 0; }
title="release: $(printf '%s, ' "${parts[@]}" | sed 's/, $//')"
echo "$title"
[ $DRY -eq 1 ] && exit 0

stamp=$(date +%Y%m%d-%H%M); br="chore/release-$stamp"; wt=".claude/worktrees/release-$stamp"
git worktree add -q -b "$br" "$wt" "$M" || { echo "ПРИЧИНА: worktree"; exit 1; }
(
  cd "$wt" || exit 1
  q() { printf '%s' "$1" | sed 's/\./\\./g'; }   # точки версии — буквально
  if [ -n "${be_new:-}" ]; then
    be_re=$(q "$be_old")
    sed -i "12s/<version>$be_re</<version>$be_new</" pom.xml
    for f in spiritus-app/pom.xml spiritus-notification/pom.xml spiritus-media/pom.xml; do
      sed -i "s#<artifactId>spiritus-parent</artifactId><version>$be_re</version>#<artifactId>spiritus-parent</artifactId><version>$be_new</version>#" "$f"
    done
    sed -i "0,/\"version\": \"$be_re\"/s//\"version\": \"$be_new\"/" postman/spiritus.postman_collection.json
    grep -q "<version>$be_new</version>" pom.xml || { echo "ПРИЧИНА: не удалось поднять pom.xml"; exit 1; }
  fi
  if [ -n "${an_new:-}" ]; then
    sed -i "s/versionCode = $an_code/versionCode = $((an_code+1))/; s/versionName = \"$(q "$an_old")\"/versionName = \"$an_new\"/" spiritus-android/app/build.gradle.kts
  fi
  git add -A && git commit -q -m "$title

Подъём версий затронутых слоёв после мёржа задач (правило 2, #474).

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>" && git push -q -u origin "$br"
) || { echo "ПРИЧИНА: коммит/push релиза не удался"; exit 1; }
pr=$(gh pr create --base master --head "$br" --title "$title" --body "Автоматический релиз мёржера (#474): подъём версий затронутых слоёв.

🤖 Generated with [Claude Code](https://claude.com/claude-code)" | grep -oE '[0-9]+$')
git worktree remove --force "$wt" >/dev/null 2>&1
echo "релизный PR #$pr"
bash scripts/harness/merge-pr.sh check "$pr" && bash scripts/harness/merge-pr.sh merge "$pr"
