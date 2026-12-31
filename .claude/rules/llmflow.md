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
  - `python3 scripts/harness/llmflow.py check` — парсинг, дубли changelog-id, расхождения версий; `check --strict` — то же, но расхождения/дубли = ошибка (так гоняет CI, job «llmflow ↔ manifest», #591);
  - `python3 scripts/harness/llmflow.py sync --issue <N>` — выровнять `expected_version` по `template_version` у всех узлов (после слияния мимо драйвера), `spec_version += 1`, запись в changelog.
  - `add-node --id arch_<тип>_<имя> --type <service|controller|repository|domain|queue|worker|external|…> --label … --notes … [--desc …] [--group grp_…] [--x X --y Y] --issue N --kind K --text …` — новый узел (template_version 1, элемент манифеста, changelog, `spec_version += 1`) (#702);
  - `add-edge --from A --to B --type dependency [--label …] [--seq S] [--id …] --issue N` — связь; на основной схеме допустим только `dependency` (остальное отклонит валидатор редактора); `edit-edge --id … [--type|--label|--seq] --issue N` — правка связи;
  - `add-group --label … --members ID… [--microservice] [--id grp_…] --issue N` — группа (флаг «микросервис» — отдельный сервис); узлы переносятся из прежних групп;
  - `note … --replace` — заменить notes узла целиком (исправление фактов); без флага — дописать.
  - `add-*`/`edit-edge` и валидация в `check` используют модель редактора [llm-flow](https://github.com/Lazarus-Tech-lab/llm-flow): `LLMFLOW_EDITOR=<путь>` или клон `.harness/llm-flow` в основном checkout'е (`gh repo clone Lazarus-Tech-lab/llm-flow .harness/llm-flow`, коммит — `EDITOR_COMMIT` в `llmflow.py`). PySide6 не нужен (CLI подкладывает заглушку). В `check`: `invalid` валидатора — ошибка, `incomplete` — предупреждение; без редактора валидация пропускается. Новые элементы проверяются валидатором **до** записи: `invalid` — отказ, файл не меняется.
  - Полная пересериализация файла моделью редактора **теряет данные** (старые записи changelog, notes сохранённых сервисов) — файл целиком через `Project.to_dict()` не сохранять, только точечные команды CLI.
- **Каталог → узел** (#560; гейт `llmflow-required` краснеет, если код менялся, а llmflow — нет). «Нет подходящего узла» для клиентов — не бывает:

  | Изменённый код | Узел |
  |---|---|
  | `spiritus-android/**` (любой UI, кит, логика) | `arch_client` |
  | `spiritus-web/**` | `arch_client` (label «Клиент (web/mobile)») |
  | `spiritus-app/**` | по пакету/классу: `llmflow.py list --grep <Сервис/Контроллер/Repository>` (`arch_svc_*`, `arch_ctrl_*`, `arch_repo_*`, `arch_dom_*`) |
  | `spiritus-notification/**` | `arch_svc_notification` / `arch_worker_notification` / `arch_repo_notification` |
  | `spiritus-media/**` | `arch_worker_media` (ffmpeg — `arch_ffmpeg`) |
  | `spiritus-app/**` — боты (#689) | `arch_svc_bot` (callback, inline, команды), `arch_svc_system` (`@spiritus`), `arch_svc_botfather`, `arch_repo_bot`, `arch_dom_bot`, `arch_queue_bot` (`bot-updates`), `arch_ext_geoip` |
  | `spiritus-bot-api/**` | группа-микросервис `spiritus-bot-api`: `arch_ctrl_botapi`, `arch_svc_botupdates`, `arch_worker_webhook`, `arch_repo_botupdates` |
  | `nginx/**` | `arch_nginx` |
  | Новый модуль/сервис/класс без узла | `add-node` (и `add-group --microservice` для отдельного сервиса), а **не** запись в «ближайший» узел |
  | `src/test/**`, `docs/**`, `scripts/**`, `.github/**`, `.claude/**` | не требуется |
- Файл читать только кусками (`list`/`show`, или `grep -n`, или Read с `offset`/`limit`): целиком это ~600 КБ.
- Композитные сервисы (`saved_services`, `version += 1`) CLI пока не меняет — править отдельно и явно указывать в описании PR.
- Формат: JSON, `indent=2`, `ensure_ascii=False`. Файл сейчас LF (CRLF, как писалось раньше, не используется) — CLI сохраняет тот формат, который нашёл.
- Скрипты `scripts/llmflow/<дата>_<issue>_<slug>.py` — история прошлых правок; новые правки — через CLI, новые скрипты не нужны.
- Поднятая версия = элемент менялся. Перед работой с узлом смотреть `show` и changelog.
- **Конфликты при слиянии с master** (#479) решает merge-драйвер `scripts/harness/llmflow_merge.py` (регистрирует `setup-merge-drivers.sh`; его вызывают `worktree.sh new` и `automerge.sh`): ключи и списки по `id` сливаются, дописки в notes склеиваются, **версии = база + приращения обеих сторон**. Если всё же остались маркеры — `python3 scripts/harness/llmflow_merge.py --resolve spiritus.llmflow sync.manifest.json`; не вышло — взять версию master и переприменить свою правку через `note`.
  Если сработал фолбэк (маркеры или «чистое» текстовое слияние), сверить версии узлов, которые меняли обе стороны: должно быть база + оба приращения.
