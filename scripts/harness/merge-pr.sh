#!/usr/bin/env bash
# Мёрж PR агентом merger (#474). Запускается ТОЛЬКО в его сессии (SPIRITUS_MERGER=1 ставит run-merger.sh;
# хук guard-bash блокирует вызов из других сессий). Прямой мёрж через gh по-прежнему заблокирован хуком.
#
#   merge-pr.sh check  <PR>             — формальные проверки + обновление ветки с origin/master + CI зелёный
#                                          → .harness/merge/<PR>.ok (SHA проверенной головы)
#   merge-pr.sh merge  <PR>             — мёрж, только если голова PR совпадает с проверенной в check
#   merge-pr.sh reject <PR> "<причина>" — «развернуть»: комментарий в PR + метка needs-work, PR остаётся открытым
#
# Выход: 0 — ок; 1 — нельзя мёржить (причина в последней строке «ПРИЧИНА: …»).
set -uo pipefail
[ "${SPIRITUS_MERGER:-}" = "1" ] || { echo "ПРИЧИНА: merge-pr.sh — только в сессии merger (run-merger.sh)"; exit 1; }
ROOT="$(git rev-parse --show-toplevel)"; cd "$ROOT"
mkdir -p .harness/merge .harness/logs
act="${1:-}"; pr="${2:-}"
[ -n "$act" ] && [ -n "$pr" ] || { sed -n '2,11p' "$0"; exit 1; }
fail() { echo "ПРИЧИНА: $*"; exit 1; }

case "$act" in
reject)
  reason="${3:-}"; [ -n "$reason" ] || fail "нужна причина"
  gh pr comment "$pr" --body "🔁 **Мёржер развернул PR** (нужна доработка):

$reason

_После правок — повторно в мёржер: \`bash scripts/harness/run-merger.sh $pr\`._" >/dev/null || fail "не удалось оставить комментарий"
  gh pr edit "$pr" --add-label needs-work >/dev/null 2>&1 || true
  rm -f ".harness/merge/$pr.ok"
  echo "развёрнут PR #$pr"; exit 0 ;;

check)
  j=$(gh pr view "$pr" --json state,isDraft,baseRefName,headRefName,body,labels,files) || fail "PR #$pr не найден"
  [ "$(jq -r .state <<<"$j")" = "OPEN" ] || fail "PR не открыт"
  [ "$(jq -r .isDraft <<<"$j")" = "false" ] || fail "PR в черновике"
  [ "$(jq -r .baseRefName <<<"$j")" = "master" ] || fail "база не master"
  head=$(jq -r .headRefName <<<"$j")
  release=0
  case "$head" in
    feature/*|fix/*) ;;
    chore/release-*) release=1 ;;
    *) fail "ветка $head не feature/*|fix/* (правило 3)" ;;
  esac
  if [ $release -eq 0 ]; then
    jq -r .body <<<"$j" | grep -Eiq '(closes|fixes|resolves) +#[0-9]+' || fail "в описании нет «Closes #N»"
  fi
  jq -r '.labels[].name' <<<"$j" | grep -qx needs-work && fail "метка needs-work — сначала снять после доработки"
  files=$(jq -r '.files[].path' <<<"$j")
  # Секреты
  echo "$files" | grep -Eq '(^|/)(\.env(\..*)?|local\.properties|[^/]*\.(key|jks|keystore|p12|pem))$' && fail "в PR файл, похожий на секрет"
  # Правило 4: TLS/пиннинг — только владелец
  echo "$files" | grep -Eiq 'CertMonitor|nginx/.*(ssl|tls|cert)|(^|/)certs?/' && fail "затронут TLS/пиннинг (правило 4) — решает владелец"

  # Ветка во временном worktree; обновляем с origin/master (так делались прошлые мёржи)
  git fetch -q origin master "$head" || fail "fetch не удался"
  wt=".claude/worktrees/merge-$pr"
  # Отдельный detached-worktree: рабочее дерево автора (оно может быть ещё открыто) не трогаем
  [ -d "$wt" ] && git worktree remove --force "$wt" >/dev/null 2>&1
  git worktree add -q --detach "$wt" "origin/$head" || fail "worktree не создан"
  (
    cd "$wt" || exit 1
    # Версии в фича-ветке не поднимают (правило 2)
    if [ $release -eq 0 ] && git diff origin/master...HEAD -- pom.xml '*/pom.xml' spiritus-android/app/build.gradle.kts postman/ \
         | grep -Eq '^[-+].*(versionCode|versionName|<version>1\.|"version": *"1\.)'; then
      echo "ПРИЧИНА: в фича-ветке подняты версии (правило 2) — это делает release.sh"; exit 1
    fi
    # Миграции Flyway — только новые файлы (старые уже применены на сервере)
    if git diff --name-status origin/master...HEAD -- '*/db/migration/*' | grep -vq '^A'; then
      echo "ПРИЧИНА: изменена/удалена существующая миграция Flyway — только новые"; exit 1
    fi
    if ! git merge-base --is-ancestor origin/master HEAD; then
      if ! git merge -q --no-edit origin/master >/dev/null 2>&1; then
        git merge --abort >/dev/null 2>&1
        echo "ПРИЧИНА: конфликт с origin/master — нужен rebase/merge автором"; exit 1
      fi
      git push -q origin "HEAD:$head" || { echo "ПРИЧИНА: push обновлённой ветки не удался"; exit 1; }
    fi
  ) || exit 1
  sha=$(git -C "$wt" rev-parse HEAD)

  # CI (build.yml) на актуальной голове. Ждём сами — это не тратит токены агента.
  for i in $(seq 1 60); do
    n=$(gh pr checks "$pr" --json name 2>/dev/null | jq length 2>/dev/null || echo 0)
    [ "${n:-0}" -gt 0 ] && break; sleep 10
  done
  timeout 3600 gh pr checks "$pr" --watch --fail-fast --interval 30 >".harness/logs/merge-$pr-ci.log" 2>&1
  rc=$?
  [ $rc -eq 0 ] || { grep -Ei 'fail|cancel' ".harness/logs/merge-$pr-ci.log" | head -5; fail "CI не зелёный (лог: .harness/logs/merge-$pr-ci.log)"; }
  cur=$(gh pr view "$pr" --json headRefOid -q .headRefOid)
  [ "$cur" = "$sha" ] || fail "голова PR изменилась во время проверки — повторить check"
  echo "$sha" > ".harness/merge/$pr.ok"
  echo "worktree: $wt"
  echo "✔ PR #$pr: формальные проверки и CI зелёные (голова $sha). Дальше — ревью диффа, затем merge/reject." ;;

merge)
  [ -f ".harness/merge/$pr.ok" ] || fail "сначала merge-pr.sh check $pr"
  ok=$(cat ".harness/merge/$pr.ok")
  cur=$(gh pr view "$pr" --json headRefOid -q .headRefOid) || fail "PR не найден"
  [ "$cur" = "$ok" ] || fail "голова PR изменилась после check — повторить check"
  git fetch -q origin master
  git merge-base --is-ancestor origin/master "$ok" 2>/dev/null || fail "master ушёл вперёд после check — повторить check"
  gh pr merge "$pr" --merge --match-head-commit "$ok" >/dev/null || fail "gh отказал в мёрже"
  rm -f ".harness/merge/$pr.ok"
  git worktree remove --force ".claude/worktrees/merge-$pr" >/dev/null 2>&1 || true
  echo "✔ PR #$pr влит в master" ;;

*) fail "неизвестное действие: $act" ;;
esac
