#!/usr/bin/env bash
# Автомёрж PR задачи (#475, решение владельца 2026-12-24): запускается из worktree ветки PR
# ПОСЛЕ зелёных гейтов и вердикта ревью OK.
#
#   automerge.sh <PR> [--dry-run]
#
# Цикл (до 5 попыток):
#   1. подтягивает origin/master в ветку (merge, без rebase/force);
#   2. отдельным коммитом «release: …» поднимает версии затронутых слоёв относительно master
#      (правило 2 CLAUDE.md: Android — versionCode+1 и patch versionName; бэкенд — patch версии
#      в pom.xml родителя и модулей + Postman);
#   3. push, включает auto-merge в GitHub (merge-коммит) и ждёт: GitHub вливает PR сам, когда
#      обязательные проверки CI зелёные и ветка не отстаёт от master (защита ветки master).
#      Отстала (другой PR влился раньше) → снова шаг 1.
#
# Коды выхода: 0 — влит; 2 — неверный вызов/грязное дерево; 3 — конфликт с master (разрешить
# вручную: git merge origin/master, правка, гейты, коммит — и запустить снова); 4 — CI красный;
# 5 — PR закрыт без мёржа; 6 — не дождались (таймаут), auto-merge остаётся включённым.
set -uo pipefail
bash "$(git rev-parse --show-toplevel)/scripts/harness/setup-merge-drivers.sh" >/dev/null 2>&1 || true   # #479: семантическое слияние llmflow
ROOT="$(git rev-parse --show-toplevel)"; cd "$ROOT"
PR="${1:-}"; DRY=0; [ "${2:-}" = "--dry-run" ] && DRY=1
[[ "$PR" =~ ^[0-9]+$ ]] || { sed -n '2,19p' "$0"; exit 2; }

say() { echo "automerge #$PR: $*"; }
branch=$(git rev-parse --abbrev-ref HEAD)
head=$(gh pr view "$PR" --json headRefName --jq .headRefName) || exit 2
[ "$branch" = "$head" ] || { say "текущая ветка $branch, а у PR — $head"; exit 2; }
case "$branch" in master|main) say "на $branch не работаем"; exit 2 ;; esac
[ -z "$(git status --porcelain --untracked-files=no)" ] || { say "есть незакоммиченные изменения"; exit 2; }

GRADLE=spiritus-android/app/build.gradle.kts
POMS="pom.xml spiritus-app/pom.xml spiritus-notification/pom.xml spiritus-media/pom.xml spiritus-bot-api/pom.xml"
POSTMAN=postman/spiritus.postman_collection.json

bump_versions() {
  # Пишет итоговое сообщение коммита в stdout, если что-то поднято.
  python3 - "$GRADLE" "$POSTMAN" $POMS <<'PY'
import re, subprocess, sys
gradle, postman, poms = sys.argv[1], sys.argv[2], sys.argv[3:]
def master(path):
    return subprocess.run(['git', 'show', f'origin/master:{path}'], capture_output=True, text=True, check=True).stdout
def patch(v):
    a = v.split('.'); a[-1] = str(int(a[-1]) + 1); return '.'.join(a)
changed = subprocess.run(['git', 'diff', '--name-only', 'origin/master...HEAD'], capture_output=True, text=True, check=True).stdout.split()
android = any(p.startswith('spiritus-android/') for p in changed)
backend = any(p.startswith(('spiritus-app/', 'spiritus-notification/', 'spiritus-media/', 'spiritus-bot-api/')) or p == 'pom.xml' for p in changed)
parts = []
if android:
    m = master(gradle)
    code = int(re.search(r'versionCode = (\d+)', m).group(1)) + 1
    name = patch(re.search(r'versionName = "([^"]+)"', m).group(1))
    s = open(gradle).read()
    s2 = re.sub(r'versionCode = \d+', f'versionCode = {code}', s, count=1)
    s2 = re.sub(r'versionName = "[^"]+"', f'versionName = "{name}"', s2, count=1)
    if s2 != s:
        open(gradle, 'w').write(s2)
    parts.append(f'Android {name} (versionCode {code})')
if backend:
    m = master('pom.xml')
    old = re.search(r'<artifactId>spiritus-parent</artifactId>\s*<version>([^<]+)</version>', m).group(1)
    new = patch(old)
    s = open('pom.xml').read()
    s = re.sub(r'(<artifactId>spiritus-parent</artifactId>\s*<version>)[^<]+(</version>)', rf'\g<1>{new}\g<2>', s, count=1)
    open('pom.xml', 'w').write(s)
    for p in poms[1:]:
        s = open(p).read()
        s = re.sub(r'(<parent>.*?<artifactId>spiritus-parent</artifactId>\s*<version>)[^<]+(</version>)', rf'\g<1>{new}\g<2>', s, count=1, flags=re.S)
        open(p, 'w').write(s)
    s = open(postman).read()
    s = re.sub(r'("version":\s*")[^"]+(")', rf'\g<1>{new}\g<2>', s, count=1)
    open(postman, 'w').write(s)
    parts.append(f'backend {new}')
if parts:
    print(', '.join(parts))
PY
}

# #513: после мёржа удаляем свой worktree и ветку. Скрипт запущен внутри дерева — уходим в основной
# репозиторий и зовём копию worktree.sh (само дерево исчезнет вместе со скриптами).
# #616: cwd уходит в основной репозиторий ДО удаления дерева; после finish никаких команд,
# зависящих от cwd (git/pwd/относительные пути), и итог всегда «влит в master» с кодом 0.
cleanup_worktree() {
  local main tmp
  main=$(dirname "$(git rev-parse --path-format=absolute --git-common-dir)")
  tmp=$(mktemp); cp scripts/harness/worktree.sh "$tmp"
  cd "$main" 2>/dev/null || cd / || true
  bash "$tmp" finish "$branch" 2>&1 || say "не удалось удалить worktree (не критично)"
  rm -f "$tmp"
}
merged_done() {
  cleanup_worktree
  say "влит в master"
  exit 0
}

auto_on=0
for attempt in 1 2 3 4 5; do
  git fetch -q origin master
  if ! git merge --no-edit -q origin/master >/dev/null 2>&1; then
    git merge --abort 2>/dev/null
    say "конфликт с master — разрешите вручную (git merge origin/master) и запустите снова"; exit 3
  fi
  msg=$(bump_versions) || { say "не удалось поднять версии"; exit 2; }
  if [ -n "$msg" ]; then
    # #732: черновик патчнота из заголовка PR → release-notes/next.md; при подъёме Android — в <версия>.md
    # повтор после подъёма версии: прежний черновик версии возвращаем в next.md и собираем заново
    mapfile -t prev < <(git diff --name-only --diff-filter=A origin/master...HEAD -- 'release-notes/*.md' | grep -v '^release-notes/next.md$')
    [ ${#prev[@]} -gt 0 ] && python3 -I scripts/harness/release_notes.py reclaim "${prev[@]}"
    title=$(gh pr view "$PR" --json title --jq .title 2>/dev/null)
    av=$(printf '%s' "$msg" | sed -n 's/^Android \([0-9.]*\) .*/\1/p')
    if [ -n "$av" ]; then python3 -I scripts/harness/release_notes.py draft "$title" --version "$av"
    else python3 -I scripts/harness/release_notes.py draft "$title"; fi
    git add -A release-notes 2>/dev/null
  fi
  if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
    git add -u
    git commit -q -m "release: $msg (#$PR)" -m "Поднято scripts/harness/automerge.sh перед мёржем." \
      -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
    say "версии: $msg"
  fi
  [ $DRY -eq 1 ] && { say "dry-run: дальше push и auto-merge"; git log --oneline -3; exit 0; }
  git push -q origin "HEAD:$branch" || { say "push не прошёл"; exit 2; }
  if [ $auto_on -eq 0 ]; then
    gh pr merge "$PR" --auto --merge >/dev/null || { say "не удалось включить auto-merge"; exit 2; }
    auto_on=1; say "auto-merge включён, жду CI"
  fi
  # Ждём до ~45 минут: влит / закрыт / отстал / CI красный.
  for _ in $(seq 1 90); do
    sleep 30
    read -r state mss < <(gh pr view "$PR" --json state,mergeStateStatus --jq '"\(.state) \(.mergeStateStatus)"')
    case "$state" in
      MERGED) merged_done ;;
      CLOSED) say "PR закрыт без мёржа"; exit 5 ;;
    esac
    if gh pr checks "$PR" --required 2>/dev/null | awk -F'\t' '$2=="fail"{f=1} END{exit !f}'; then
      say "обязательные проверки CI красные"; exit 4
    fi
    case "$mss" in
      BEHIND) say "ветка отстала от master — подтягиваю (попытка $((attempt+1)))"; continue 2 ;;
      DIRTY) continue 2 ;;
    esac
  done
  say "не дождался мёржа; auto-merge остаётся включённым"; exit 6
done
say "5 попыток подтянуть master исчерпаны"; exit 6
