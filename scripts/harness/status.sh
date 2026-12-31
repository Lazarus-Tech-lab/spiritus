#!/usr/bin/env bash
# Статус дочерних сессий run-issues.sh: status.sh — таблица, status.sh <N> — последние 15 шагов задачи.
exec python3 "$(dirname "$0")/status.py" "$@"
