# CLAUDE.md — рабочие заметки по Spiritus

Файл для ИИ-ассистента (и людей), работающего с репозиторием. **Пополнять по мере развития проекта**: новые решения, грабли, изменения структуры — в соответствующий раздел и в «Журнал».

Связанные документы: [docs/REVIEW.md](docs/REVIEW.md) (ревью), [docs/ROADMAP.md](docs/ROADMAP.md) (план, чек-листы задач), [spiritus.md](spiritus.md) (исходная спецификация API/схемы — «источник истины» для бэка), [README.md](README.md).

## ⚠️ Обязательные правила (от владельца)

1. **`spiritus.llmflow` — модель архитектуры, по которой работала локальная LLM.** Любая работа должна с ним сверяться, а **любое изменение кода отражается в нём**: описания методов/notes узлов (`diagrams[0].nodes`), таблицы (`db_schema_diagram`), сущности, композиты (`saved_services`), плюс запись в `changelog`. У изменённых узлов `template_version += 1`, у композитов `version += 1`; те же версии — в `sync.manifest.json` (`intent.elements.<id>.expected_version`), там же `project_info.spec_version += 1` на каждое изменение спеки.
   - **Поднятая версия в llmflow = элемент менялся.** Перед работой с узлом смотреть его версию и `changelog`. Владелец и его локальная LLM работают по этому файлу (схема → одобрение → код), поэтому llmflow обновляется всегда, даже если план согласован текстом.
   - Файл — JSON с CRLF и `indent=2`, `ensure_ascii=False`. Править скриптом на Python (load → изменить → `json.dumps(..., ensure_ascii=False, indent=2) + '\n'` → заменить `\n` на `\r\n`), тогда diff минимальный. Пример — скрипт в журнале за 2026-12-15.
2. **Меняется бэкенд → поднимается версия** в `pom.xml` (родитель + `<parent>` в трёх модулях; semver: новая миграция/поведение — minor, фикс — patch). Android — `versionCode`/`versionName` в `spiritus-android/app/build.gradle.kts`. Dockerfile'ы берут `target/<module>-*.jar`, версию в них менять не нужно. Postman-коллекция тоже несёт версию.
3. **Одна задача — одна ветка** `feature/<номер-issue>-<кратко>` или `fix/<номер-issue>-<кратко>` (других типов нет; задачи — [GitHub Issues](https://github.com/Lazarus-Tech-lab/spiritus/issues), процесс — [docs/TEAM.md](docs/TEAM.md); старая `feature/review-stage-0-1` доживает до мёржа). В основную ветку (**`master`**, не `main`) напрямую не коммитим; мёрж и конфликты решаются отдельно. Всё, что попадает в `master`, автоматически уезжает на сервер и в приложения — см. [docs/DEPLOY.md](docs/DEPLOY.md).
4. **Сервер использует самоподписанный сертификат**, ключи только у владельца. На Android это решено TOFU-пиннингом (`CertMonitor`), не «доверять всему».

## Контекст

- Мессенджер, ориентир по UX — **Telegram (Android)**. Основная платформа — Android-клиент; веб — вторичный.
- Код изначально сгенерирован локальной LLM по `spiritus.md` / `spiritus.llmflow`. Владелец — друг пользователя; пользователь помогает с ревью и развитием.
- Язык общения, комментариев, коммитов и документации — **русский**. Коммиты в стиле Conventional Commits с русским описанием: `feat(spiritus-android): ...`, `fix(spiritus-app): ...`, `docs: ...`.

## Структура

| Модуль | Стек | Порт | Назначение |
|---|---|---|---|
| `spiritus-app` | Java 21, Spring Boot 3.4, JPA, Flyway | 8080 | REST API, вся бизнес-логика, миграции БД |
| `spiritus-notification` | Spring Boot | 8081 | Консьюмер RabbitMQ `message.created` → таблица `notifications` → SSE `/api/events/stream`, presence в Redis |
| `spiritus-media` | Spring Boot + ffmpeg | 8082 | Опциональный воркер оптимизации медиа (`MEDIA_WORKER_ENABLED`) |
| `spiritus-android` | Kotlin 2.0, Compose (BOM 2024.09), OkHttp, DataStore, CameraX | — | Основной клиент |
| `spiritus-web` | React 18 + Vite | 9845 | Веб-клиент (`src/App.jsx` — почти всё в одном файле) |
| `nginx` | — | 80→443 (наружу `HTTPS_PORT`, по умолч. 7788) | TLS, маршрутизация `/api/**` и SSE |

### Бэкенд (`ru.spiritus`) — гексагональная архитектура
- `domain/` — чистые классы без Spring/JPA. Инварианты — здесь.
- `application/port/out/` — интерфейсы репозиториев и внешних систем; `application/service/` — use-case'ы (`ChatService`, `MessageService`, `AuthService`, `AttachmentService`, `StickerPackService`, `UserService`).
- `infrastructure/` — JPA-адаптеры (`persistence/adapter`, `persistence/entity`), security (JWT-фильтр), Redis presence, RabbitMQ, `LocalFileStorage`, ffmpeg.
- `web/` — контроллеры, DTO (`web/dto/*WebDtos.java`), `ApiMapper`, обработчик ошибок.
- Ошибки — через `ApiException.validation/notFound/forbidden/conflict/...` → единый `ErrorResponse`.
- Миграции: `spiritus-app/src/main/resources/db/migration/V{N}__*.sql`. Только **новые** файлы, существующие не править. `notification`/`media` используют ту же БД без Flyway (`ddl-auto: validate`) — при изменении таблиц, которые они читают, обновить их JPA-entity.

### Android (`ru.spiritus.android`)
- `MainActivity` — single activity, `singleTask`; deep-link в чат через extra `open_chat_id` → `pendingChatId`.
- `ui/AppRoot.kt` — самописная навигация (`backstack` из `Dest`), обработка `pendingChatId`.
- Экран чата разбит по файлам (#3): `ui/ChatScreens.kt` — только сборка `ChatScreen` (шапка, лента, поле ввода, отправка, вложения); `ChatTimeline.kt` — `ChatTimelineState` (история, пагинация, SSE/опрос, E2EE-сессия, `displayMessages`); `ChatRecorders.kt` — `VoiceRecorderState`/`VideoNoteRecorderState` (запись, таймеры, CameraX); `ChatRecordingUi.kt` — оверлей кружка, панели голосового, `RecordButton` с жестами; `ChatDialogs.kt` — меню сообщения, правка, удаление, прочтения; `ChatBubbles.kt` — `MessageBubble`, `VoiceBubble`, `VideoBubble`, `StickerBubble`; `ChatAttachments.kt` — скачивание/расшифровка, сохранение, меню ⋮, `AttachPreviewDialog`; `ChatRecordingTrim.kt` — обрезка; `CommentsScreen.kt`, `SearchInChatScreen.kt`, `ForwardPickerScreen.kt`. Новое — в эти файлы или рядом, не в `ChatScreen`.
- `ui/Composer.kt` — поле ввода (`TextFieldState`, вставка картинок через `contentReceiver`); кнопка записи передаётся слотом из `ChatScreen`.
- `ui/VoiceWaveform.kt` — `WaveformCodec` (уровни ↔ base64 для `Attachment.waveform`), `WaveformBars`, `RecordingDot`.
- `ui/theme/Theme.kt` — палитры (`ThemeIds`: dynamic / material / `vim:<name>`), `SpiritusTheme`; `ui/theme/ThemeMode.kt` — режим и расписание (`ThemePrefs`), `ThemeModeSelector.kt` — выбор режима.
- `ui/MessagePanel.kt` — интегрированная панель эмодзи/стикеров (помнит вкладку). `ui/AttachSheet.kt` — своя галерея (камера, частичный доступ). `ui/MediaViewer.kt` — просмотр фото. `ui/MediaCompress.kt` — сжатие фото и копирование чужих Uri в кэш.
- `ui/Permissions.kt` — `rememberPermissionRequest` (запрос в момент действия + диалог «Открыть настройки»). `ui/OnboardingScreen.kt` — теперь только экран «Разрешения» в настройках (`PermissionsContent`); при старте ничего не спрашиваем, кроме уведомлений после входа (`ShareScreens.kt`).
- `ui/ShareScreens.kt` — «Поделиться» в Spiritus (`SharePayload`, `SharePickerScreen`), `NotificationPermissionPrompt`.
- `data/ApiClient.kt` — весь REST, refresh по 401. `data/SseClient.kt` — SSE с бэкоффом. `data/CertMonitor.kt` — TLS (сейчас warn-only, см. ревью §1.1).
- `service/SseDaemonService.kt` — foreground-сервис SSE + системные уведомления (`maybeNotify`), `BootReceiver`.
- `core/SecretCrypto.kt` — E2EE (X25519 + HKDF + AES-256-GCM). `core/SettingsStore.kt` — DataStore-настройки.
- Строки: `res/values/strings.xml` (en) и `res/values-ru/strings.xml` — **добавлять в оба**.
- Состояния местами строковые (`recState`, `recordMode`, `tab`) — при касании переводить в enum.

## Команды

```bash
# Весь стек
docker compose up --build
# Только инфраструктура для локального запуска бэка
docker compose up -d postgres redis rabbitmq
mvn -pl spiritus-app spring-boot:run
mvn -pl spiritus-notification spring-boot:run

# Тесты бэка (H2, профиль test)
mvn test
mvn -pl spiritus-app test -Dtest=MessageServiceTest

# Android (нужны JDK 17+ и SDK 35; sdk.dir в local.properties)
cd spiritus-android
./gradlew assembleDebug
./gradlew testDebugUnitTest

# Web
cd spiritus-web && npm ci && npm run dev
```

Окружение пользователя: Windows 11, репозиторий в `E:\spiritus`. Есть JDK 17 (Temurin), Android SDK (`%LOCALAPPDATA%\Android\Sdk`, платформы 35/37; 34 Gradle докачивает), Docker, `gh`. **Нет Maven и JDK 21** — тесты бэка гонять в Docker:

```bash
MSYS_NO_PATHCONV=1 docker run --rm -v "E:/spiritus:/src" -v spiritus-m2:/root/.m2 -w /src maven:3.9-eclipse-temurin-21 \
  bash -c "apt-get update -qq && apt-get install -y -qq ffmpeg >/dev/null && mvn -q -B test"
```

CI/CD (подробно — [docs/DEPLOY.md](docs/DEPLOY.md)):
- `.github/workflows/build.yml` — каждый push в любую ветку и PR: `mvn verify` (Java 21, с ffmpeg), Android `testDebugUnitTest assembleDebug` (артефакт APK), web `npm run build`, сборка Docker-образов без публикации.
- `.github/workflows/release.yml` — после зелёного build на `master`/`main`: образы в `ghcr.io/<owner>/spiritus-*` (`latest`, версия pom, `sha-…`), подписанный APK в Release `android-v<versionName>` (только если такого релиза ещё нет и заданы секреты `ANDROID_*`), опциональный deploy по SSH (`DEPLOY_*`).
- Сервер: `docker-compose.prod.yml` (образы вместо build) + `scripts/server-update.sh` по systemd-таймеру (`scripts/systemd/`).
- Android: `data/AppUpdater.kt` + `ui/AppUpdateDialog.kt` — проверка релизов GitHub раз в 6 ч; имя ассета `spiritus-<versionName>-<versionCode>.apk` — контракт между release.yml и приложением (тест `AppUpdaterNameTest`).
- **Чтобы раздать новую версию приложения, обязательно поднимать `versionCode` и `versionName`** — иначе релиз не создастся.

## Правила работы

- Перед изменением API — сверяться с `spiritus.md`; если меняем контракт — обновить DTO на бэке, `data/Dto.kt` на Android, `spiritus-web/src/lib/api.js`, Postman-коллекцию и при необходимости `spiritus.md`.
- Новое событие реалтайма = публикация в RabbitMQ из `spiritus-app` (после коммита, как `RabbitMessageEventPublisher`) + обработка в `spiritus-notification` + разбор в `SseClient`/`SseHub` на Android.
- В Android-UI не раздувать `ChatScreen` дальше: новый функционал — отдельные composable и держатели состояния (`remember…State`) по образцу `ChatTimeline.kt`/`ChatRecorders.kt`.
- Разрешения запрашивать в момент использования (см. ROADMAP 3.1), не в онбординге.
- После выполнения задачи из ROADMAP — отметить чек-бокс `[x]` и добавить строку в «Журнал».
- Секреты не коммитить (`.env`, `*.key`, `local.properties` уже в `.gitignore`).

## Известные грабли

- `pendingChatId` в `AppRoot` нужно читать через `collectAsState()` — ключ `LaunchedEffect` должен быть значением, а не объектом StateFlow (исправлено в 1.1.0).
- Навигационный `backstack` в `remember`, а не `rememberSaveable` — сбрасывается при пересоздании Activity (исправлено в #41, 1.11.7: `rememberSaveable` + `MainNavStateSaver` в `ui/MainNav.kt`).
- `notifications.is_read` выставляет `MessageService.markRead` (с 1.1.0, native UPDATE в app). App-сторона маппит все колонки `notifications`, т.к. тесты на H2 строят схему через `create-drop`, а не Flyway — **новые колонки таблиц нужно маппить в обоих модулях**, иначе native-запросы упадут в тестах.
- Android-эвристика «уведомления старше старта стрима − 30 с не показывать» в `SseDaemonService` оставлена как страховка.
- Реалтайм (с 1.3.0): `message.created` → уведомления (`notifications`), а правки/удаления/прочтения/«печатает…» — лёгкие `ChatEvent` через очередь `chat-events` без записи в БД. Декларация очереди `chat-events` должна совпадать в app и notification (иначе RabbitMQ отвергнет `PRECONDITION_FAILED`). С #48 (1.6.0) там же `chat.updated`/`user.updated` (ключ `user.#` — вторая привязка той же очереди) и `message.created` — только автору для его других устройств; `ParticipantResponse.updatedAt` сбрасывает кэш аватарки. Новые строки Android — в отдельный `strings_<фича>.xml` (см. `strings_realtime.xml`).
- Тесты бэка на H2 без Flyway: SQL миграций (Postgres-специфичный) тестами **не проверяется** — проверять на `docker compose up`.
- `docker compose up` требует `JWT_SECRET` в `.env` (с 1.1.0).
- Интеграционный тест стикеров (`V4FlowIntegrationTest.stickerPackFlow`) вызывает **настоящий ffmpeg**: без него в PATH падает с «invalid PNG image». В Docker-команде выше доставлять `apt-get install -y ffmpeg`, в CI он ставится шагом.
- Release собирается с R8 (с 1.5.1). Новые классы, которые достаются рефлексией, — правило в `app/proguard-rules.pro`; `@Serializable` уже покрыты. Проверять `assembleRelease` на эмуляторе, а не только debug. `targetSdk` не поднимать до 35 без #11 — Android 15 гасит `dataSync`-сервис через 6 ч в сутки.
- В `spiritus-android/gradle.properties` нельзя прописывать `org.gradle.java.home` — путь машинно-специфичный и ломает сборку на Windows и в CI (был Linux-путь, убран в 1.1.0).
- Волна голосовых настоящая (с 1.3.0); у старых сообщений без `waveform` рисуется псевдо-волна по id. В SECRET-чатах волна не отправляется.
- `MediaStore`: `LIMIT` в `sortOrder` на Android 11+ запрещён — лимит через `Bundle` (`loadRecentMedia`).
- `decodeSampled` принимает фабрику потока: один `InputStream` нельзя читать дважды (раньше превью больших фото было пустым).
- Uri из буфера обмена/клавиатуры/«Поделиться» сразу копировать в кэш (`MediaCompress.copyToCache`) — права на чтение временные.
- N+1 в `ChatService.listMyChats` и `ApiMapper.toMessageResponse` — **устранён в #12** (1.9.0): батч-запросы на страницу и батч-маппинг ленты; остаются точечные N+1 на профили участников (`toParticipantResponse`) и превью ответов (`toReplyPreview`).
- Сертификат nginx в `nginx/certs/` — самоподписанный dev; ключ генерируется локально и не в git.

## Журнал

| Дата | Что сделано |
|---|---|
| 2026-12-15 | Репозиторий склонирован в `E:\spiritus`. Ветка `docs/review-and-roadmap`: добавлены `docs/REVIEW.md`, `docs/ROADMAP.md`, этот файл. Код не менялся, сборка не запускалась. |
| 2026-12-15 | Ветка `feature/review-stage-0-1` (от `docs/review-and-roadmap`; в master не сливается до решения владельца), **backend и Android 1.1.0**: deep-link из уведомления, TOFU-пиннинг TLS + cleartext только в debug, пометка уведомлений прочитанными + ограниченный SSE-снапшот + ретенция + миграция V5, скрытие вложений удалённых сообщений, запрет правки SECRET, ffmpeg без зависаний, порты инфраструктуры на 127.0.0.1, обязательный `JWT_SECRET`, CI GitHub Actions. llmflow/manifest обновлены скриптом (changelog `changelog_v1_1_0`). |
| 2026-12-15 | Там же, **Android 1.2.0**: доставка обновлений — `release.yml` (GHCR + GitHub Release + SSH-deploy), `docker-compose.prod.yml`, `scripts/server-update.sh` + systemd-таймер, самообновление приложения (`AppUpdater`), подпись release из секретов CI, `.gitattributes` (LF для `*.sh`), `docs/DEPLOY.md`. Бэкенд-код не менялся. llmflow: `changelog_android_1_2_0_delivery`. |
| 2026-12-15 | Там же, **backend 1.2.0 + Android 1.3.0** — ROADMAP этапы 2–3 без контактов: поле ввода как в TG, вставка из буфера и «Поделиться», живая волна + `Attachment.waveform` (V6), своя галерея с камерой, сжатие, просмотрщик, шапка → профиль, разрешения по запросу, без батареи при старте, heartbeat 60 с. Контакты/папки/каналы из плана убраны. llmflow: `changelog_v1_2_0_android_1_3_0`. |
| 2026-12-15 | `master` ← `feature/review-stage-0-1` (PR #32, совмещено с клиентом друга из PR #2). Задачи заведены (#3–#31), процесс — `docs/TEAM.md`. **#3** (`feature/3-chat-screen-split`): `ChatScreens.kt` 4053 → 1083 строки, состояние ленты и записи вынесено в держатели, поведение не менялось. llmflow: `changelog_merge_android_client_cache`, `changelog_3_chat_screen_split`. |
| 2026-12-15 | **#4** (`feature/4-realtime-events`), **backend 1.3.0 + Android 1.4.0**: `ChatEvent` (message.updated/deleted, chat.read, chat.typing) → RabbitMQ `chat.#` → очередь `chat-events` (TTL 30 с) → `ChatEventService` → SSE; `GET` одного сообщения, `POST /typing`. Android: `SseEvent.Chat`, лента подтягивает изменения, «печатает…» в шапке. llmflow: `changelog_4_realtime_events`. |
| 2026-12-15 | **#5** (`feature/5-theme-mode`), **Android 1.5.0**: тема = палитра + режим (`ui/theme/ThemeMode.kt`: как в системе / светлая / тёмная / по расписанию), старые id `material_dark`, `vim:x:dark` читаются без миграции, иконки статус-бара по теме приложения. Бэкенд не менялся. llmflow: `changelog_5_theme_mode`. |
| 2026-12-15 | **#6** (`feature/6-maintenance`), **Android 1.5.1**: Gradle 8.11.1, AGP 8.7.3, compileSdk 35, R8 в release (проверено на эмуляторе с мок-сервером: вход, список чатов, лента). targetSdk 35 отложен до #11, свой keystore — за владельцем. llmflow: `changelog_6_maintenance`. |
| 2026-12-16 | **#8** (`feature/8-reply`), **backend 1.4.0 + Android 1.6.0**: ответ на сообщение — `messages.reply_to_message_id` (V7), `replyToMessageId` в отправке, цитата `replyTo` в `MessageResponse`; Android `ui/ChatReply.kt` (свайп, панель, цитата). Проверено на эмуляторе с мок-сервером. llmflow: `changelog_8_reply`. |
| 2026-12-16 | **#9** (`feature/9-reactions`), **backend 1.5.0 + Android 1.7.0**: реакции — `message_reactions` (V8, одна на пользователя), `PUT/DELETE …/messages/{id}/reaction`, `reactions` в `MessageResponse`, событие `message.reactions` через `chat-events`; Android `ui/ChatReactions.kt` (чипы, ряд в меню, двойной тап, оптимистично с откатом). Проверено на эмуляторе с мок-сервером. llmflow: `changelog_9_reactions`. |
| 2026-12-15 | **#48** (`feature/48-device-sync`), **backend 1.6.0 + Android 1.8.0**: синхронизация устройств одного аккаунта без перезапуска — лёгкие события через `chat-events` без БД: `user.updated` (профиль/аватарка/папки; адресаты — автор + собеседники по общим чатам), `chat.updated` (создание чата, участники, роли, настройки канала, папка чата), `message.created` — только автору (получатели — по-прежнему через `notification.created`). Ключ `user.#` — вторая привязка той же очереди (декларация не менялась). `ParticipantResponse.updatedAt` — версия для сброса дискового кэша аватарки. Android: лента подтягивает своё сообщение с другого устройства (дедуп по id), список/шапка перечитываются по событиям, свой `user.updated` — `MainViewModel.refreshProfile()`; страховка — `SseHub.foregroundTick` из `MainActivity.onStart` и перечитывание при (пере)подключении SSE. Ограничение: удалённый из группы пользователь `chat.updated` не получает (на переднем плане список перечитается). Веб по-прежнему слушает только `notification.created`. llmflow: `changelog_48_device_sync`. |
| 2026-12-15 | **#25 + #27** (`feature/27-mentions-ui`), **backend 1.7.0 + Android 1.9.0**: упоминания @ник полным стеком — бэкенд: таблица `message_mentions` (V9), разбор `MentionParser` при отправке/правке/пересылке (только участники, не автор; в SECRET не разбирается — шифротекст), `ChatResponse.mentionUnreadCount`, флаг `mentioned` в SSE `notification.created`. Android: подсказки участников при вводе «@» (`ui/ChatMentions.kt` + чистая `ui/MentionLogic.kt`), подсветка упоминаний в пузырях с тапом → профиль (детектор в Initial-проходе не ломает long-press и двойной тап #9), бейдж «@N» в списке вместо общего счётчика; демон уведомляет при `mentioned` даже мимо настроек типа (предвестник mute B7 — самой фичи mute пока нет). **Только GROUP/CHANNEL:** в DIRECT/SECRET/SELF упоминаний нет вообще (ни подсказок, ни подсветки, ни счётчика, сервер не записывает строки) — «@ник» там обычный текст. llmflow: `changelog_25_27_mentions`. |
| 2026-12-15 | **Android 1.9.1** (`fix/27-android-1.9.1`): подъём `versionName`/`versionCode` (11 → 12) для нового релиза — тег `android-v1.9.0` уже существует, а `release.yml` создаёт релиз только для нового `versionName`; ассет — `spiritus-1.9.1-12.apk` (контракт `AppUpdaterNameTest`). |
| 2026-12-16 | Локальная LLM (Qwen4-35B-A3B UD-IQ4_XS на Strata 0.2.28 через Unsloth Studio 2026.12.9, harness — Claude Code `unsloth start claude --print …`) + ревью Claude: **#44** (без «Сказать привет» в SELF/CHANNEL), **#60** («Имя печатает…» в группах и списке чатов, `ui/ChatTyping.kt`), **#57** (пустой DIRECT не в списке — фильтр в `JpaChatRepository`; профиль не создаёт чат), **#59** (`GET …/messages/{id}/reactions`, `ui/ReactionUsersSheet.kt`). **Backend 1.8.0, Android 1.10.0.** Брифы для локалки: точные строки файлов, «большие файлы не читать целиком», только целевой тест-класс. |
| 2026-12-16 | **#65** (`feature/65-local-llm-pipeline`): конвейер `scripts/local-llm/pipeline.py` + скилл `/llm` — режим вручную (`mode local` ПК свободен / `cloud` бесплатные модели opencode с ротацией / `pause`), очередь по метке `llm` (не больше 5 PR без ревью), бриф из комментария «## Бриф» или от самого кодера, кодер коммитит без push → сборка/тесты (+ запрет поднимать версии) → самопроверка свежей сессией только-для-чтения, до 3 кругов/2 ч → PR (draft, если не одобрено) → финальное ревью Claude и мёрж. Прогоны: #49 локалкой (8 мин, PR #66), #50 DeepSeek-free (3 мин, PR #68; самопроверка пропустила подъём версии). Подробно — `scripts/local-llm/README.md`. |
| 2026-12-16 | Первые задачи через конвейер #65: **#49** (локальная Qwen, PR #66 — уведомления чатов одной группой со сводным «Чатов: N», `service/MessageNotificationGroup.kt`) и **#50** (DeepSeek-free, PR #68 — `<monochrome>`-слой иконки для тематических значков Android 13+, `drawable/ic_launcher_monochrome.xml`). **Android 1.11.0** (versionCode 14). llmflow: `changelog_49_notification_group`, `changelog_50_themed_icon`. |
| 2026-12-16 | **#12** (`feature/12-backend-n-plus-1`), **backend 1.9.0**: устранён N+1 (§3.1 ревью). `ChatService.listMyChats` — участники, последние сообщения, непрочитанные и упоминания батч-запросами (`findParticipantsByChatIds`, `findLastByChatIds`, `countUnreadByChatIds`, `countUnreadMentionsByChatIds`), маппинг последних сообщений пачкой (`ApiMapper.toChatResponses`). Лента/история/поиск/комментарии — `toMessageResponses`: вложения (`AttachmentService.forMessages`), реакции, счётчики комментариев (`countCommentsByPostIds`) и read-статистика по уже загруженным участникам (`readStats` перегружен). Тест `ChatServiceTest.listMyChatsLoadsParticipantsAndCountersInBatch`. llmflow/manifest: 9 узлов + композит `comp_message_exchange`, `spec_version` 21, `changelog_12_backend_n_plus_1`. |
| 2026-12-16 | **#58** (`fix/58-secret-chat-decrypt`), **Android 1.11.1** (versionCode 15): секретный чат не расшифровывал текст. Причина: свой hello попадал в `learnFromMessages`, и собственный pub сохранялся как ключ собеседника (сессия = DH(свой priv, свой pub)); значение оставалось в prefs навсегда. Фикс: `SecretSession.learnFromMessage` отбрасывает собственный pub, `peerPublic` игнорирует испорченное сохранённое значение (настоящий hello перезаписывает); хранилище вынесено в интерфейс `SecretKeyStore` (`SessionStore`), тест `SecretSessionTest` (in-memory store: обмен hello, свой hello, починка). `assembleDebug` + `testDebugUnitTest` зелёные. llmflow/manifest: `arch_client` v21, `changelog_58_secret_decrypt`, `spec_version` 22. |
| 2026-12-16 | **#46** (`fix/46-camera-stays-busy`), **Android 1.11.1** (versionCode 15): камера оставалась занятой после съёмки аватарки/ухода с экрана записи кружка. `ChatRecorders.kt`: `ProcessCameraProvider.unbindAll()` при переходе в `idle`/`preview` и в `release()` (dispose composable), `capture = null` — раньше биндинг CameraX жил по lifecycle активити и камера не закрывалась. `assembleDebug` + `testDebugUnitTest` зелёные. llmflow/manifest: `arch_client` v21, `changelog_46_camera_unbind`, `spec_version` 22. |
| 2026-12-16 | **#46** (`fix/46-camera-stays-busy`), **Android 1.11.1** (versionCode 15): камера оставалась занятой после съёмки аватарки/ухода с экрана записи кружка. `ChatRecorders.kt`: `ProcessCameraProvider.unbindAll()` при переходе в `idle`/`preview` и в `release()` (dispose composable), `capture = null` — раньше биндинг CameraX жил по lifecycle активити и камера не закрывалась. `assembleDebug` + `testDebugUnitTest` зелёные. llmflow/manifest: `arch_client` v21, `changelog_46_camera_unbind`, `spec_version` 22. |
| 2026-12-16 | **#10** (`feature/10-multi-select`), **Android 1.11.2** (versionCode 16): мультивыбор сообщений → переслать/удалить (ROADMAP A5). «Выбрать» в меню сообщения включает режим выбора; тап/долгое нажатие переключает сообщение (рамка), шапка «Выбрано: N» с пересылкой и удалением, поле ввода скрыто, «Назад» выходит из режима. `Dest.ForwardPicker` хранит список id — ForwardPickerScreen пересылает каждое; удаление только своих сообщений (`deleteOwn`) с подтверждением. Новый `ui/ChatSelection.kt` (`SelectionTopBar`, `Set<String>.toggle`), строки в обоих `strings.xml`. llmflow: `changelog_10_multi_select`, `arch_client` 25, `spec_version` 26. |
| 2026-12-16 | **#93** (`fix/93-presence-background`), **backend 1.10.0 + Android 1.11.3** (versionCode 17) + web: «в сети» больше не горит при свёрнутом приложении. Presence отвязан от SSE-подписки (её держит фоновый демон Android): online ставит клиент на переднем плане (`POST /api/users/me/presence`, TTL ~150 с, раз в ~60 с) и снимает при уходе в фон (`DELETE`; `UserService.clearPresence` пишет lastSeenAt). `EventStreamService` presence не трогает, на disconnect последней подписки — только lastSeenAt (страховка). `PresencePort.delete`; Android `MainViewModel.onAppForeground/onAppBackground` + lifecycle-observer в `AppRoot`; веб — по `visibilitychange`. Демон продолжает слушать сообщения. llmflow: `changelog_93_presence_foreground`, `arch_client` 26, `spec_version` 27. |
| 2026-12-16 | Чистка экрана чатов (`feature/chats-filter-cleanup`), **Android 1.11.4** (versionCode 18): убраны чипы-фильтры по типу (Все/Личные/Группы/Каналы) — остался поиск по названию; ряд папок показывается только если пользователь их явно создал (+ «Без папки»). Удалены неиспользуемые строки `filter_*` из обоих `strings.xml`. llmflow: `changelog_chats_filter_cleanup`, `arch_client` 27, `spec_version` 28. |
| 2026-12-16 | **#7 + #85** (`feature/7-mute-pin-clear`), **backend 1.11.0 + Android 1.11.4** (versionCode 18): mute чата, закрепление чатов/сообщений, «очистить историю» и настройки уведомлений на одной модели. В `chat_participants` — `muted_until`, `pinned_at`, `notify_preview/sound/vibrate`; закреплённое сообщение — новая `pinned_messages` (одно на чат, V10). API: `PATCH /api/chats/{id}/notifications`, `PUT/DELETE /api/chats/{id}/pin`, `PUT/DELETE /api/chats/{id}/pinned-messages`, `DELETE /api/chats/{id}/messages`; закреплённые чаты первыми в списке, mute подавляет системные уведомления (`notification.created` несёт `muted`). Android: меню чата, баннер закреплённого, диалог уведомлений, иконки в списке (`ui/ChatNotifications.kt`). llmflow: `changelog_7_85_chat_settings`, `arch_client` 27, `spec_version` 28. |
| 2026-12-16 | Экран чатов, продолжение (`feature/chats-filter-cleanup`), **Android 1.11.5** (versionCode 19): убрано и поле ввода «Фильтр чатов» — текстовый фильтр по списку удалён, остаются иконка поиска в шапке (глобальный поиск) и папки; строка `chats_filter_hint` удалена из обоих `strings.xml`. llmflow: `changelog_chats_filter_field_removed`, `arch_client` 28, `spec_version` 29. |
| 2026-12-16 | **#42** (`fix/42-media-ui`), **Android 1.11.6** (versionCode 20): медиа-превью и меню. В списке чатов превью последнего сообщения по типу (🎤 голосовое с длительностью, 📹 видеосообщение, 🖼 фото, 📹 видео, стикер; 📎 имя файла — только у документов). ⋮ убраны со всех медиа (голосовые, кружки, стикеры, картинки, видео) — «Сохранить»/«Открыть» переехали в меню сообщения по долгому нажатию. Старт новой записи гасит плееры (общий `VoicePlayback`) и сбрасывает автовоспроизведение; последнее голосовое больше не остаётся в режиме автозапуска. llmflow: `changelog_42_media_ui`, `arch_client` 30, `spec_version` 31. |
| 2026-12-17 | **#41** (`fix/41-povorot-ekrana-vykidyvaet-iz`), **Android 1.11.7** (versionCode 21): поворот экрана больше не выкидывает из открытого чата/профиля/настроек. Стек навигации и вкладка сохраняются через `rememberSaveable` + `MainNavStateSaver` (`ui/MainNav.kt`: `Dest.encode`/`destFromKey`, разделитель \u001F); неизвестный ключ → откат на `[Dest.Main]`. Тесты round-trip и Saver в `MainNavTest`. Черновик ввода и позиция ленты при повороте по-прежнему пересоздаются (`remember` — отдельная задача). llmflow: `changelog_41_rotation_backstack`, `arch_client` 31, `spec_version` 32. |
| 2026-12-17 | **#11** (`feature/11-push-bez-vechnogo-demona`), **backend 1.12.0 + Android 1.12.0** (versionCode 20): UnifiedPush — пуш-.ping `{chatId,messageId}` через дистрибьютора без вечного SSE-демона (ROADMAP этап 4), **без Firebase/Google**. Бэкенд: `push_registrations` (V11; ≤10 endpoint'ов на пользователя, уникальность по (user, endpoint)), `GET/POST /api/users/me/push-registrations` + `DELETE …/{id}` (`PushService`: валидация http/https ≤500, идемпотентный upsert); spiritus-notification — `PushDispatcher`/`HttpPushSender` (async POST на каждый endpoint, mute чата подавляет только пуш, ошибки не влияют на SSE). Android: пакет `push/` (константы протокола — `UnifiedPush.kt`, приёмник `UpReceiver`, разбор `PushPing`), `<queries>` + receiver в манифесте, секция «Пуш-уведомления» в настройках уведомлений (`ui/PushSettings.kt`, строки `strings_push.xml`), `syncPush` при входе/старте, снятие регистрации при logout; уведомление рисует дистрибьютор, демон SSE — страховка (targetSdk остаётся 34). Ограничение v1: настройки уведомлений по типу чата — клиентские, push уходит на все endpoint'ы без фильтра по типу; константы REGISTER_RESULT/MESSAGE помечены TODO — сверить вручную с ntfy. llmflow: `changelog_11_push_unified`, `arch_ctrl_user` 3, `arch_svc_user` 4, `arch_worker_notification` 6, `arch_client` 30, `spec_version` 31. |
| 2026-12-17 | **#42** (`fix/42-media-imya-fayla-v`): дубликат #42 — только верификация, код не менялся. Все три пункта (типизированные превью в списке чатов, ⋮ не рисуется у медиа, остановка плееров при старте записи) уже реализованы в коммите `0839635` (PR #99, Android 1.11.6); подтверждено чтением кода (`mediaPreview` в `MainTabsScreen.kt:618`, условие ⋮ в `ChatBubbles.kt:326`, сброс `autoPlayVoiceId`/`VoicePlayback.stopAll()` в `ChatScreens.kt:300-301`) и зелёными `testDebugUnitTest assembleDebug`. |
| 2026-12-17 | **#43** (`feature/43-nazhatie-i-vydelenie-soobscheniya`), Android: зона нажатия и подсветка сообщения — вся строка чата. `combinedClickable` (долгий тап → меню, двойной тап → быстрая реакция, тап в мультивыборе) и подсветка (`primary` alpha 0.10 на всю ширину, без скругления) перенесены с `Surface` пузыря на внешний `Box` строки в `ui/ChatBubbles.kt` (`MessageBubble`); пустое место рядом с пузырём (в т.ч. у стикеров и кружков, где пузыря нет вовсе) теперь реагирует. Внутренние кнопки (play голосового/видео, тап стикера → пак, чипы реакций, упоминания) сохраняют приоритет; свайп-для-ответа и прокрутка ленты не затронуты. `testDebugUnitTest` + `assembleDebug` зелёные. llmflow: `changelog_43_row_tap_zone`, `arch_client` 31, `spec_version` 32. |
