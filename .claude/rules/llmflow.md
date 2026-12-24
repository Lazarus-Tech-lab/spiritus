---
paths:
  - "spiritus.llmflow"
  - "sync.manifest.json"
  - "scripts/llmflow/**"
  - "scripts/harness/llmflow.py"
---

# spiritus.llmflow — правила обновления

Полное правило — CLAUDE.md, пункт 1. Здесь — как это делать быстро и не сломать файл.

- **Не править `spiritus.llmflow` и `sync.manifest.json` через Edit/Write.** Хук блокирует прямую правку. Использовать CLI:
  - `python3 scripts/harness/llmflow.py list --grep <слово>` — найти узел (id, версия);
  - `python3 scripts/harness/llmflow.py show --node <id>` — заметки и версия в манифесте;
  - `python3 scripts/harness/llmflow.py note --node <id> --issue <N> --kind feat|fix|refactor|docs --text "…" [--notes "…"] [--slug …]` — `template_version += 1`, заметка, changelog, `expected_version`, `spec_version += 1`;
  - `python3 scripts/harness/llmflow.py check` — парсинг, дубли changelog-id, расхождения версий.
- Файл читать только кусками (`list`/`show`, или `grep -n`, или Read с `offset`/`limit`): целиком это ~600 КБ.
- Композитные сервисы (`saved_services`, `version += 1`) CLI пока не меняет — править отдельно и явно указывать в описании PR.
- Формат: JSON, `indent=2`, `ensure_ascii=False`. Файл сейчас LF (CRLF, как писалось раньше, не используется) — CLI сохраняет тот формат, который нашёл.
- Скрипты `scripts/llmflow/<дата>_<issue>_<slug>.py` — история прошлых правок; новые правки — через CLI, новые скрипты не нужны.
- Поднятая версия = элемент менялся. Перед работой с узлом смотреть `show` и changelog.
- **Конфликты при слиянии с master** (#479) решает merge-драйвер `scripts/harness/llmflow_merge.py` (регистрирует `setup-merge-drivers.sh`; его вызывают `worktree.sh new` и `automerge.sh`): ключи и списки по `id` сливаются, дописки в notes склеиваются, **версии = база + приращения обеих сторон**. Если всё же остались маркеры — `python3 scripts/harness/llmflow_merge.py --resolve spiritus.llmflow sync.manifest.json`; не вышло — взять версию master и переприменить свою правку через `note`.
  Если сработал фолбэк (маркеры или «чистое» текстовое слияние), сверить версии узлов, которые меняли обе стороны: должно быть база + оба приращения.
