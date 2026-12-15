#!/usr/bin/env bash
# Автообновление сервера Spiritus из основной ветки.
#
# 1. git fetch + fast-forward рабочей копии (docker-compose, nginx.conf, сам скрипт);
# 2. docker compose pull — свежие образы из GHCR (их публикует release.yml);
# 3. docker compose up -d — пересоздаются только контейнеры, у которых сменился образ/конфиг.
#
# Запуск: вручную, по systemd-таймеру (scripts/systemd/) или шагом deploy в CI.
# Переменные: SPIRITUS_BRANCH (по умолчанию master).
set -euo pipefail

cd "$(dirname "$(readlink -f "$0")")/.."
BRANCH="${SPIRITUS_BRANCH:-master}"
COMPOSE=(docker compose -f docker-compose.yaml -f docker-compose.prod.yml)

log() { echo "[$(date '+%F %T')] $*"; }

# Не запускаться параллельно (таймер + CI одновременно).
exec 9>"/tmp/spiritus-update.lock"
if ! flock -n 9; then
  log "обновление уже идёт, выходим"
  exit 0
fi

if [ ! -f .env ] || ! grep -q '^JWT_SECRET=..*' .env; then
  log "ОШИБКА: в .env нет JWT_SECRET (см. .env.example)"
  exit 1
fi

git fetch --quiet origin "$BRANCH"
local_rev=$(git rev-parse HEAD)
remote_rev=$(git rev-parse "origin/$BRANCH")
if [ "$local_rev" != "$remote_rev" ]; then
  log "код: $local_rev -> $remote_rev"
  git merge --ff-only --quiet "origin/$BRANCH"
  # Скрипт мог обновиться сам — перезапускаем уже новую версию.
  if [ -z "${SPIRITUS_UPDATE_REEXEC:-}" ]; then
    flock -u 9
    SPIRITUS_UPDATE_REEXEC=1 exec "$0" "$@"
  fi
fi

"${COMPOSE[@]}" pull --quiet
"${COMPOSE[@]}" up -d --remove-orphans
docker image prune -f >/dev/null
log "готово: $(git rev-parse --short HEAD), $("${COMPOSE[@]}" images --format '{{.Repository}}:{{.Tag}}' 2>/dev/null | grep spiritus | sort -u | tr '\n' ' ')"
