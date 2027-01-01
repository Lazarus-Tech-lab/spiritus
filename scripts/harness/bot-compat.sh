#!/usr/bin/env bash
# #736: проверка совместимости Bot API со сторонними библиотеками (python-telegram-bot, aiogram, Telegraf, grammY).
# Поднимает тестовый стек bot-compat/docker-compose.yml (postgres, redis, rabbitmq, app, bot-api, nginx с TLS),
# прогоняет bot-compat/driver.py и удаляет стек вместе с томами. Секреты и сертификат генерируются на лету.
#
#   bash scripts/harness/bot-compat.sh                 # все четыре библиотеки
#   bash scripts/harness/bot-compat.sh aiogram grammy  # выборочно
#
# Переменные: BOT_COMPAT_SKIP_MVN=1 — jar-ы уже собраны; BOT_COMPAT_NO_BUILD=1 — образ раннера уже есть
# (spiritus-botcompat-runner:local, так делает CI); BOT_COMPAT_KEEP=1 — не удалять стек после прогона.
#   Те же режимы флагами: --skip-mvn, --no-build, --keep.
set -euo pipefail

LIBS=()
for a in "$@"; do
  case "$a" in
    --skip-mvn) BOT_COMPAT_SKIP_MVN=1 ;;
    --no-build) BOT_COMPAT_NO_BUILD=1 ;;
    --keep) BOT_COMPAT_KEEP=1 ;;
    *) LIBS+=("$a") ;;
  esac
done

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
DIR="$ROOT/bot-compat"
WORK="$(mktemp -d "${TMPDIR:-/tmp}/bot-compat.XXXXXX")"
LOGS="$ROOT/.harness/logs"
mkdir -p "$LOGS" "$WORK/certs"

if [[ "${BOT_COMPAT_SKIP_MVN:-}" != 1 ]]; then
  echo "== сборка jar-ов spiritus-app и spiritus-bot-api"
  mvn -B -ntp -q -f "$ROOT/pom.xml" -pl spiritus-app,spiritus-bot-api -am package -DskipTests >"$LOGS/bot-compat-mvn.log" 2>&1 \
    || { tail -n 40 "$LOGS/bot-compat-mvn.log"; exit 1; }
fi
cp "$(ls "$ROOT"/spiritus-app/target/spiritus-app-*.jar | grep -v -- '-sources\|-javadoc' | head -1)" "$WORK/app.jar"
cp "$(ls "$ROOT"/spiritus-bot-api/target/spiritus-bot-api-*.jar | grep -v -- '-sources\|-javadoc' | head -1)" "$WORK/bot-api.jar"

# Самоподписанный сертификат с именем nginx — как на проде, клиенты доверяют только ему.
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj "/CN=nginx" \
  -addext "subjectAltName=DNS:nginx,DNS:localhost,IP:127.0.0.1" \
  -keyout "$WORK/certs/server.key" -out "$WORK/certs/server.crt" >/dev/null 2>&1
chmod 644 "$WORK/certs/server.key" "$WORK/certs/server.crt"
chmod 755 "$WORK" "$WORK/certs"

export COMPAT_WORK="$WORK"
export JWT_SECRET="$(openssl rand -base64 48 | tr -d '\n')"
export BOT_INTERNAL_SECRET="$(openssl rand -hex 32)"
export DB_PASSWORD="$(openssl rand -hex 16)"
export RABBITMQ_PASSWORD="$(openssl rand -hex 16)"

COMPOSE=(docker compose -f "$DIR/docker-compose.yml")

cleanup() {
  local code=$?
  if [[ $code -ne 0 ]]; then
    "${COMPOSE[@]}" logs --no-color spiritus-app spiritus-bot-api >"$LOGS/bot-compat-stack.log" 2>&1 || true
    echo "логи стека: .harness/logs/bot-compat-stack.log (последние строки bot-api и app):"
    "${COMPOSE[@]}" logs --no-color --tail 30 spiritus-bot-api spiritus-app 2>/dev/null | grep -iE "error|exception|warn" | tail -n 30 || true
  fi
  if [[ "${BOT_COMPAT_KEEP:-}" != 1 ]]; then
    "${COMPOSE[@]}" --profile run down -v --remove-orphans >/dev/null 2>&1 || true
    rm -rf "$WORK"
  fi
  exit $code
}
trap cleanup EXIT

if [[ "${BOT_COMPAT_NO_BUILD:-}" != 1 ]]; then
  echo "== сборка образа раннера"
  "${COMPOSE[@]}" --profile run build runner >"$LOGS/bot-compat-build.log" 2>&1 \
    || { tail -n 40 "$LOGS/bot-compat-build.log"; exit 1; }
fi

echo "== стек"
"${COMPOSE[@]}" up -d --quiet-pull postgres redis rabbitmq spiritus-app spiritus-bot-api nginx >/dev/null 2>&1 \
  || { "${COMPOSE[@]}" up -d postgres redis rabbitmq spiritus-app spiritus-bot-api nginx; exit 1; }

echo "== сценарии"
"${COMPOSE[@]}" --profile run run --rm --no-deps runner "${LIBS[@]}"
