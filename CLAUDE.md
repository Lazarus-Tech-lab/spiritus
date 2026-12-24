# CLAUDE.md — рабочие заметки по Spiritus

Файл для ИИ-ассистента (и людей). Он грузится в контекст **каждой** сессии, поэтому держим его коротким (< 15 КБ): детали по модулям — в `.claude/rules/*.md` (подгружаются при работе с соответствующими файлами), журнал — в `docs/JOURNAL.md`, схема работы агентов — в `docs/harness/ORCHESTRATION.md`.

Связанные документы: [docs/FEATURES.md](docs/FEATURES.md) (функциональность, тесты, зоны риска), [docs/harness/ORCHESTRATION.md](docs/harness/ORCHESTRATION.md) (роли агентов, поток задачи), [docs/harness/SMOKE.md](docs/harness/SMOKE.md) (проверка на устройстве), [docs/TEAM.md](docs/TEAM.md) (процесс), [docs/DEPLOY.md](docs/DEPLOY.md), [docs/REVIEW.md](docs/REVIEW.md), [docs/ROADMAP.md](docs/ROADMAP.md), [spiritus.md](spiritus.md) (спецификация API/схемы — источник истины для бэка), [README.md](README.md).

## ⚠️ Обязательные правила (от владельца)

1. **`spiritus.llmflow` — модель архитектуры, по которой работает локальная LLM владельца.** Сверяться с ним перед работой, а **любое изменение кода отражать в нём**: notes узлов, таблицы, сущности, `changelog`; `template_version += 1` у изменённых узлов, те же версии — в `sync.manifest.json` (`expected_version`, `spec_version += 1`). Поднятая версия = элемент менялся. Обновлять **только** через `python3 scripts/harness/llmflow.py` (см. `.claude/rules/llmflow.md`); читать файл кусками, он ~600 КБ.
2. **Меняется бэкенд → поднимается версия** в `pom.xml`; Android — `versionCode`/`versionName` в `spiritus-android/app/build.gradle.kts`; Postman-коллекция тоже несёт версию. В фича-ветках версии руками **не поднимаем** — это делает `scripts/harness/automerge.sh` отдельным коммитом `release: …` перед мёржем (или мёржер вручную).
3. **Одна задача — одна ветка** `feature/<issue>-<кратко>` или `fix/<issue>-<кратко>` (других типов нет), от свежего `origin/master`. В **`master`** (не `main`) напрямую не коммитим, мёржим только через PR. Всё, что попало в `master`, автоматически уезжает на сервер и в приложения ([docs/DEPLOY.md](docs/DEPLOY.md)). Агент открывает PR (`Closes #N`) и **мёржит сам только через `scripts/harness/automerge.sh`** — после зелёных гейтов и вердикта ревью OK; GitHub вливает при зелёном CI и ветке, не отстающей от master (решение владельца 2026-12-24, #475). Прямой `gh pr merge` — только с подтверждением владельца.
4. **Сервер использует самоподписанный сертификат — это штатный режим.** На Android — **тихий** TOFU-пиннинг (`CertMonitor`): первое подключение закрепляет отпечаток молча; несовпадение — обрыв (fail-closed), это не трогать. **Не добавлять** диалоги/проверки, которые блокируют или усложняют самоподписанный сертификат (был #150 → откачен в #236). Ужесточение — только по явному решению владельца.

## Контекст

- Мессенджер, ориентир по UX — **Telegram (Android)**. Основная платформа — Android; веб — вторичный. Приоритеты: P1 чат/сообщения/текст, P2 медиа в чате, P3 голосовые/кружки.
- Код изначально сгенерирован локальной LLM по `spiritus.md` / `spiritus.llmflow`.
- Язык общения, комментариев, коммитов и документации — **русский**. Conventional Commits с русским описанием: `feat(spiritus-android): … (#N)`, `fix(spiritus-app): …`, `docs: …`.

## Структура

| Модуль | Стек | Порт | Назначение |
|---|---|---|---|
| `spiritus-app` | Java 21, Spring Boot 3.4, JPA, Flyway | 8080 | REST API, бизнес-логика, миграции БД |
| `spiritus-notification` | Spring Boot | 8081 | RabbitMQ → `notifications` → SSE `/api/events/stream`, presence в Redis |
| `spiritus-media` | Spring Boot + ffmpeg | 8082 | Опциональный воркер медиа |
| `spiritus-android` | Kotlin 2.0, **классические View (свой UI-кит, без Compose с #253)**, RecyclerView, OkHttp, DataStore, Room, CameraX | — | Основной клиент |
| `spiritus-web` | React 18 + Vite | 9845 | Веб-клиент (`src/App.jsx` — почти всё) |
| `nginx` | — | 80→443 (`HTTPS_PORT`, 7788) | TLS, `/api/**`, SSE, фронт на `/` |

Архитектура бэка, карта Android-кода и грабли — в `.claude/rules/android.md`, `backend.md`.

## Как работать (агентам)

- **Из чата: `/work <запрос | номера issue | open>`** — создаёт issue, делит на волны и запускает свежие сессии на каждую. **Одна задача — `/feature <issue>`** (оркестратор: план → ветка в worktree → разработка → гейты → ревью → llmflow → PR). Роли и правила — `docs/harness/ORCHESTRATION.md`.
- Проверка перед PR: `bash scripts/harness/gate.sh` (только затронутые слои, вывод свёрнут). Не гонять полные сборки «на всякий случай» и не читать их логи целиком.
- Большие файлы (`spiritus.md`, `spiritus.llmflow`, `REQUIREMENTS.md`, `docs/ROADMAP.md`, `docs/JOURNAL.md`) читать только через grep/`offset`+`limit`/CLI — хук блокирует чтение целиком.
- Перед изменением API сверяться с `spiritus.md`; смена контракта = DTO бэка + `data/Dto.kt` + `spiritus-web/src/lib/api.js` + Postman + при необходимости `spiritus.md`.
- Разрешения на Android запрашивать в момент использования, не в онбординге.
- Строки Android — в оба `values/` и `values-ru/`.
- Секреты не коммитить (`.env`, `*.key`, `local.properties` в `.gitignore`).
- Новая запись о завершённой работе — строка в конец таблицы `docs/JOURNAL.md`; при крупных фичах обновить `docs/FEATURES.md` (в т.ч. «Зоны риска»).
- Не проверено на устройстве — **так и писать** в PR; UI-изменения проверять по `docs/harness/SMOKE.md`.

## Журнал

Весь журнал — `docs/JOURNAL.md` (новые записи в конец таблицы).
