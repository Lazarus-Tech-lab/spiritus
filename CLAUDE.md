# CLAUDE.md — рабочие заметки по Spiritus

Файл для ИИ-ассистента (и людей), работающего с репозиторием. **Пополнять по мере развития проекта**: новые решения, грабли, изменения структуры — в соответствующий раздел и в «Журнал».

Связанные документы: [docs/REVIEW.md](docs/REVIEW.md) (ревью), [docs/ROADMAP.md](docs/ROADMAP.md) (план, чек-листы задач), [spiritus.md](spiritus.md) (исходная спецификация API/схемы — «источник истины» для бэка), [README.md](README.md).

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
- `ui/ChatScreens.kt` — **огромный**: `ChatScreen` (~строки 181–1920) содержит поле ввода, запись голоса/кружков, отправку, пагинацию. Ориентиры: поле ввода ~1325–1440, запись голоса `startVoiceRecording` ~480, `RecordingWaveform` в конце файла, `MessageBubble`, `VoiceBubble`, `AttachPreviewDialog`, `CommentsScreen`, `SearchInChatScreen`, `ForwardPickerScreen`.
- `ui/MessagePanel.kt` — интегрированная панель эмодзи/стикеров. `ui/AttachSheet.kt` — своя галерея последних медиа.
- `ui/OnboardingScreen.kt` — запрос разрешений (сейчас всё сразу + батарея).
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

# Android (нужны JDK 17+ и SDK 34; sdk.dir в local.properties)
cd spiritus-android
./gradlew assembleDebug
./gradlew testDebugUnitTest

# Web
cd spiritus-web && npm ci && npm run dev
```

Окружение пользователя: Windows 11, репозиторий в `E:\spiritus`. Работоспособность сборок на этой машине ещё **не проверялась** (наличие JDK 21 / Android SDK / Docker — уточнить при первой сборке и записать сюда).

## Правила работы

- Перед изменением API — сверяться с `spiritus.md`; если меняем контракт — обновить DTO на бэке, `data/Dto.kt` на Android, `spiritus-web/src/lib/api.js`, Postman-коллекцию и при необходимости `spiritus.md`.
- Новое событие реалтайма = публикация в RabbitMQ из `spiritus-app` (после коммита, как `RabbitMessageEventPublisher`) + обработка в `spiritus-notification` + разбор в `SseClient`/`SseHub` на Android.
- В Android-UI не раздувать `ChatScreen` дальше: новый функционал поля ввода/записи выносить в отдельные файлы/composable + состояние в ViewModel.
- Разрешения запрашивать в момент использования (см. ROADMAP 3.1), не в онбординге.
- После выполнения задачи из ROADMAP — отметить чек-бокс `[x]` и добавить строку в «Журнал».
- Секреты не коммитить (`.env`, `*.key`, `local.properties` уже в `.gitignore`).

## Известные грабли

- `LaunchedEffect(activity?.pendingChatId, …)` ключуется объектом StateFlow, а не значением → тап по уведомлению не открывает чат у живого приложения (ROADMAP 1.1).
- `notifications.is_read` никогда не становится `true`; при подписке SSE отдаётся весь бэклог; на Android он отсекается эвристикой «старше старта стрима − 30 с» (ROADMAP 1.2).
- В реалтайм уходит только `message.created`; правки/удаления/прочтения — нет.
- `FfmpegCliAdapter` не читает вывод процесса → возможны зависания на таймауте.
- `RecordingWaveform` — статичная декорация, не уровень микрофона.
- N+1 в `ChatService.listMyChats` и `ApiMapper.toMessageResponse` (на каждое сообщение — вложения, комментарии, все участники для readStats).
- Сертификат nginx в `nginx/certs/` — самоподписанный dev; ключ генерируется локально и не в git.

## Журнал

| Дата | Что сделано |
|---|---|
| 2026-12-15 | Репозиторий склонирован в `E:\spiritus`. Ветка `docs/review-and-roadmap`: добавлены `docs/REVIEW.md`, `docs/ROADMAP.md`, этот файл. Код не менялся, сборка не запускалась. |
