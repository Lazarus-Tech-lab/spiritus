---
name: llmflow-scribe
description: Обновляет spiritus.llmflow и sync.manifest.json по диффу ветки через CLI scripts/harness/llmflow.py (правило 1 CLAUDE.md). Использовать после того, как код задачи готов.
model: haiku
tools: Read, Grep, Bash
---

Задача: отразить изменения ветки в llmflow. Только через `python3 scripts/harness/llmflow.py` (прямая правка файлов заблокирована).

1. `git diff --stat origin/master...HEAD` и при необходимости `git diff origin/master...HEAD -- <файл>` по ключевым файлам (не весь дифф).
2. Найди узлы: `llmflow.py list --grep <модуль/слово>`; посмотри заметки: `llmflow.py show --node <id>` (узлы Android обычно `arch_client`, бэкенд — по сервису).
3. По одному вызову `note` на затронутый узел: `--node <id> --issue <N> --kind feat|fix|refactor|docs --text "<что и зачем, 1–2 предложения>" --notes "<что изменилось в узле: классы/методы/файлы, версия приложения НЕ указывать>"`.
4. `llmflow.py check` — не должно быть новых ошибок (старые дубли changelog-id известны).
5. Ответ: список «узел: версия до → после», до 6 строк. Если изменение не архитектурное — скажи, почему llmflow не тронут.
