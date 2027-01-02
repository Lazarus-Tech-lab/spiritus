# Проект: spiritus

## 1. Суть проекта

Базовый мессенджер для общения. Бэкенд: личные чаты 1-на-1 и беседы, сообщения и вложения, отдельный сервис уведомлений на RabbitMQ и доставка через SSE. Профиль: аватарка (публичная отдача), статус-текст до 255 символов, онлайн собеседника и «был в сети» по Redis presence + lastSeenAt, поиск пользователей по @nickname. Сессии устройств и выход из аккаунта, пересылка сообщений, «Избранное», поиск по чату с фильтрами медиа/ссылок/документов, голосовые и видеосообщения до 3 минут, админ-лимит загрузки (по умолчанию 4 ГБ), каналы с комментариями и серверные папки чатов (до 10 на пользователя). Весь внешний трафик входит через NGINX (443, TLS-терминация), порты бэкенда наружу не публикуются. Read-receipts по lastReadAt, стикерпаки с конвертацией PNG/WebP/GIF в WebP с альфой на лету (GIF — в анимированный WebP, снапшоты переживают удаление пака), секретные E2EE-чаты (сервер хранит шифротекст 24 часа, дальше только устройства) и опциональный медиа-воркер на ffmpeg (пережимка по нагрузке). Минимальная реализация по чистой архитектуре с упором на поддерживаемость и расширяемость.

## 2. Стек
- **Язык:** Java
- **Фреймворк:** Spring Boot 3

## 3. Архитектурные схемы

### Схема: Основная схема архитектуры

**Блоки:**
| ID | Тип | Название | Примечания |
| --- | --- | --- | --- |
| arch_client | Клиент | Клиент (web/mobile) | REST (JSON) для команд и чтения; SSE — подписка на события после входа. Весь входящий трафик идёт через NGINX. |
| arch_nginx | API-шлюз | NGINX (reverse proxy / TLS) | Терминирует HTTPS (443), HTTP (80) редиректит на HTTPS. Маршруты: / -> spiritus-web (статика фронтенда, vite preview :9845 внутри сети), /api/** и /api/public/avatars/** -> spiritus-app; /api/events/stream -> SSE-upstream (proxy_buffering off, длинный read-timeout, chunked). Сжатие gzip на периметре (gzip_proxied any, json/text/css/js/svg, min 1024; SSE и медиа не сжимаются) — плюс server.compression у бэка, двойного сжатия нет. client_max_body_size=100m (админ-лимит загрузки 1-4096 МБ применяется приложением; большие файлы клиент грузит чанками по 512 КБ), limit_req на /api/auth/*. |
| arch_ctrl_auth | Контроллер | AuthController | Регистрация, вход, обновление access-токена, активные сессии и выход из аккаунта. |
| arch_ctrl_user | Контроллер | UserController | Профиль текущего пользователя и просмотр профиля по id. |
| arch_ctrl_chat | Контроллер | ChatController | Чаты 1-на-1, беседы, каналы и «Избранное» (SELF): создание, список, участники, роли, папки. |
| arch_ctrl_message | Контроллер | MessageController | Отправка (текст, вложения, стикеры, секретные сообщения), пересылка, поиск и фильтры сообщений, комментарии к постам канала, отметка о прочтении. |
| arch_ctrl_attachment | Контроллер | AttachmentController | Предварительная загрузка вложений (multipart), затем привязка к сообщению. |
| arch_ctrl_events | Контроллер | EventController (SSE) | Server-Sent Events: text/event-stream, heartbeat, события только текущего пользователя. |
| arch_ctrl_stickerpack | Контроллер | StickerPackController | Стикерпаки: создание/каталог/установка в профиль, загрузка PNG/WebP/GIF (конвертация в WebP с альфой на лету; GIF — в анимированный). |
| arch_ctrl_admin | Контроллер | AdminController | Системные настройки платформы (только ADMIN). |
| arch_svc_auth | Сервис | AuthService |  |
| arch_svc_user | Сервис | UserService |  |
| arch_svc_chat | Сервис | ChatService |  |
| arch_svc_message | Сервис | MessageService |  |
| arch_svc_attachment | Сервис | AttachmentService |  |
| arch_svc_settings | Сервис | AdminSettingsService |  |
| arch_svc_stickerpack | Сервис | StickerPackService |  |
| arch_dom_user | Домен | Домен: User | id, username (уникален, @nickname для поиска), displayName, passwordHash, role (USER\|ADMIN), avatarStorageKey (nullable), statusText (nullable, чистый текст до 255), lastSeenAt (nullable). Без Spring/JPA. |
| arch_dom_chat | Домен | Домен: Chat | type: DIRECT \| GROUP \| SELF («Избранное», ровно один на пользователя) \| CHANNEL \| SECRET (пара, E2EE); title для GROUP/CHANNEL; allowComments только для CHANNEL; createdBy; инварианты ролей участников. Без Spring/JPA. |
| arch_dom_message | Домен | Домен: Message | chatId, senderId, body (может быть пустым только с вложениями; в SECRET — шифротекст), nonce (SECRET), expiresAt (SECRET: createdAt+24ч, дальше на сервере удаляется), parentMessageId (комментарий к посту), forwardedFrom* (оригинал и снапшот @nickname при пересылке), createdAt/editedAt/deletedAt. Без Spring/JPA. |
| arch_dom_attachment | Домен | Домен: Attachment | messageId=null до отправки; uploaderId; kind (IMAGE/AUDIO/VIDEO/VOICE/VIDEO_MESSAGE/DOCUMENT/STICKER); durationSec обязателен для VOICE/VIDEO_MESSAGE (VOICE без верхнего лимита, VIDEO_MESSAGE ≤180); waveform — base64 формы волны (≤100 байт), только VOICE; stickerId/stickerPackId — снапшот отправленного стикера; processingStatus/processed* — вариант медиа-воркера; fileName/contentType/sizeBytes/storageKey. Без Spring/JPA. |
| arch_dom_notification | Домен | Домен: Notification | recipientId, chatId, messageId (nullable), type=message.created, isRead=false. Без Spring/JPA. |
| arch_repo_user | Репозиторий | UserRepository | Порт приложения + Spring Data JPA адаптер: по username/id; префиксный поиск по @nickname (lower(username) LIKE nick%, limit 20, без себя); поля профиля, аватарки, статуса, role и lastSeenAt; папки чатов пользователя (подсчёт для лимита 10). |
| arch_repo_chat | Репозиторий | ChatRepository | Порт + JPA: чаты пользователя (включая SELF, CHANNEL и SECRET), поиск DIRECT/SECRET по паре участников и SELF по владельцу, участники с ролями, lastReadAt и chatFolderId. |
| arch_repo_message | Репозиторий | MessageRepository | Порт + JPA: сохранение (включая parent/forwardedFrom, nonce/expiresAt для SECRET), курсорная история с read-полями по lastReadAt, поиск подстроки по body, фильтры MEDIA/LINKS/DOCUMENTS по видам вложений, комментарии по parentMessageId, выборка истекших SECRET-сообщений для cleanup, мягкое удаление. |
| arch_repo_attachment | Репозиторий | AttachmentRepository | Порт + JPA: метаданные вложений с kind/durationSec, стикер-снапшоты (stickerId/stickerPackId), processingStatus и processed-вариант для медиа-воркера, выборка неприсоединённых вложений владельца. |
| arch_repo_notification | Репозиторий | NotificationRepository | Порт + JPA: сохранение уведомлений, непрочитанные по recipientId. |
| arch_repo_session | Репозиторий | UserSessionRepository | Порт + JPA: сессии устройств (активные = revokedAt is null и expiresAt > now), отзыв одной/всех сессий, lastActivityAt при refresh. |
| arch_repo_settings | Репозиторий | SystemSettingRepository | Порт + JPA: singleton-строка system_settings (maxUploadSizeMb, updatedBy/updatedAt); чтение лимита при каждой загрузке. |
| arch_repo_stickerpack | Репозиторий | StickerPackRepository | Порт + JPA: паки (каталог, soft-delete), стикеры пака, установленные паки (UserStickerPack, лимит 120 стикеров в паке проверяет сервис). |
| arch_auth | Авторизация | Авторизация (Spring Security, JWT) | Stateless: фильтр проверяет access JWT (claims: sub, sid=sessionId, role) на защищённых эндпоинтах, без токена — 401; административные endpoint-ы требуют role=ADMIN (403). BCrypt для паролей. |
| arch_db | База данных | PostgreSQL | Основная БД: JPA/HikariCP, Flyway-миграции. Источник истины для чатов, сообщений и уведомлений. |
| arch_cache | Кэш | Redis (кэш и статусы) | Дешёвый presence: ключ presence:{userId} с TTL ~150 с = online; ставит и продлевает клиент на переднем плане (POST /api/users/me/presence), снимает при уходе в фон (DELETE); кэш списка чатов/профилей. Не источник истины: lastSeenAt хранится в БД. |
| arch_queue | Очередь | RabbitMQ (очередь уведомлений) | Exchange spiritus.events, routing key message.created; durable очередь notifications; ack после сохранения уведомления. |
| arch_fs | Файловая система | Файловое хранилище | Адаптер FileStorage: put/get/delete по storageKey; вложения — attachments/{uuid}, аватарки — avatars/{uuid}.{ext} с публичной отдачей по userId, стикеры — stickers/{uuid}.webp (старые — .webm); в БД — только метаданные. |
| arch_queue_media | Очередь | RabbitMQ (очередь медиа-обработки) | Durable очередь media-processing с приоритетами: IMAGE — high/сразу, AUDIO — normal, VIDEO — low с задержкой; DLQ после ретраев. Если воркер выключен, задачи просто копятся. |
| arch_ffmpeg | Внешний сервис | FFmpeg (CLI-адаптер) | Внешний ffmpeg: стикеры PNG/WebP/GIF -> WebP 512x512 с альфой синхронно при загрузке (GIF и анимированный WebP — в настоящий анимированный WebP: детект сигнатуры/флага ANIM, loop 0, ≤6 с, ≤15 fps); медиа-воркер пережмает картинки/аудио/видео в оптимизированные варианты. Таймауты на каждый вызов. |
| arch_svc_notification | Сервис | NotificationService |  |
| arch_worker_notification | Воркер | NotificationWorker | Слушает RabbitMQ: десериализует message.created, идемпотентно (messageId+recipientId) вызывает NotificationService; ack после успешной обработки, retry -> DLQ. Отдельный процесс. |
| arch_svc_events | Сервис | EventStreamService (SSE-хаб) |  |
| arch_worker_media | Воркер | MediaProcessingWorker (ffmpeg) | ОПЦИОНАЛЬНЫЙ отдельный процесс (MEDIA_WORKER_ENABLED=false — воркер не работает, всё остаётся в оригиналах): забирает media-processing; IMAGE сразу (high), AUDIO при CPU-нагрузке ниже ~70%, VIDEO отложенно (low, min задержка ~30 мин, только на низкой нагрузке). Перед задачей проверяет загрузку CPU, при высокой — сон/перенос; конкурентность 1; ретраи x3 -> DLQ. Через ffmpeg пишет оптимизированный вариант (processed* у Attachment), оригинал остаётся fallback'ом; секретные шифрованные файлы пропускает (SKIPPED). Стикеры не обрабатывает — их конвертация синхронная при загрузке. |

**Связи:**
| № | Из блока | В блок | Тип связи | Метка |
| --- | --- | --- | --- | --- |
| 1 | Клиент (web/mobile) | NGINX (reverse proxy / TLS) | Зависимость | весь входящий HTTP/HTTPS |
| 2 | NGINX (reverse proxy / TLS) | AuthController | Зависимость | /api/auth/** -> spiritus-app |
| 3 | NGINX (reverse proxy / TLS) | UserController | Зависимость | /api/users/**, /api/public/avatars/** -> spiritus-app |
| 4 | NGINX (reverse proxy / TLS) | ChatController | Зависимость | /api/chats/** -> spiritus-app |
| 5 | NGINX (reverse proxy / TLS) | MessageController | Зависимость | /api/chats/**/messages/** -> spiritus-app |
| 6 | NGINX (reverse proxy / TLS) | AttachmentController | Зависимость | /api/attachments/** -> spiritus-app (body до админ-лимита) |
| 7 | NGINX (reverse proxy / TLS) | EventController (SSE) | Зависимость | /api/events/stream -> SSE-upstream: buffering off, длинный timeout |
| 8 | NGINX (reverse proxy / TLS) | AdminController | Зависимость | /api/admin/** -> spiritus-app (только ADMIN) |
| 9 | NGINX (reverse proxy / TLS) | StickerPackController | Зависимость | /api/sticker-packs/** -> spiritus-app |
| 10 | NGINX (reverse proxy / TLS) | Статика фронтенда (spiritus-web) | Зависимость | / -> spiritus-web:9845 (vite preview, тот же origin, что и API) |
| — | UserController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | ChatController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | MessageController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | AttachmentController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | EventController (SSE) | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | AdminController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | StickerPackController | Авторизация (Spring Security, JWT) | Зависимость | проверка access JWT (401 без токена) |
| — | AuthController | AuthService | Зависимость | register/login/refresh |
| — | UserController | UserService | Зависимость | профиль |
| — | ChatController | ChatService | Зависимость | чаты и участники |
| 2 | MessageController | MessageService | Зависимость | сообщения |
| — | AttachmentController | AttachmentService | Зависимость | загрузка и отдача файлов |
| — | EventController (SSE) | EventStreamService (SSE-хаб) | Зависимость | открыть/закрыть SSE-подписку |
| — | AdminController | AdminSettingsService | Зависимость | настройки загрузки (только ADMIN) |
| — | StickerPackController | StickerPackService | Зависимость | стикерпаки: CRUD, каталог, установка |
| — | AuthService | Домен: User | Зависимость | инварианты User |
| — | UserService | Домен: User | Зависимость | инварианты User |
| — | ChatService | Домен: Chat | Зависимость | инварианты Chat |
| — | ChatService | Домен: User | Зависимость | участники-Users |
| — | MessageService | Домен: Message | Зависимость | инварианты Message |
| — | MessageService | Домен: Chat | Зависимость | проверка участника, updatedAt |
| — | AttachmentService | Домен: Attachment | Зависимость | метаданные Attachment |
| — | NotificationService | Домен: Notification | Зависимость | инварианты Notification |
| — | AuthService | UserRepository | Зависимость | порт UserRepository |
| — | AuthService | UserSessionRepository | Зависимость | порт UserSessionRepository: сессии и выход |
| — | AuthService | ChatService | Зависимость | при регистрации создаёт SELF-диалог |
| — | UserService | UserRepository | Зависимость | порт UserRepository |
| — | ChatService | ChatRepository | Зависимость | порт ChatRepository |
| — | ChatService | UserRepository | Зависимость | проверить участников |
| 3 | MessageService | ChatRepository | Зависимость | проверка участника и lastReadAt |
| 4 | MessageService | MessageRepository | Зависимость | порт MessageRepository |
| 5 | MessageService | AttachmentRepository | Зависимость | привязать вложения |
| — | MessageService | AttachmentService | Зависимость | claimForMessage |
| — | MessageService | UserRepository | Зависимость | снапшот @nickname автора при пересылке |
| — | MessageService | StickerPackService | Зависимость | resolveStickerForSending: снапшот стикера в сообщение |
| — | UserService | ChatRepository | Зависимость | назначение папки участнику чата |
| — | UserService | SystemSettingRepository | Зависимость | текущий лимит загрузки для аватарки |
| — | AttachmentService | SystemSettingRepository | Зависимость | текущий лимит загрузки maxUploadSizeMb |
| — | AdminSettingsService | SystemSettingRepository | Зависимость | чтение/запись лимита загрузки |
| — | AttachmentService | AttachmentRepository | Зависимость | порт AttachmentRepository |
| — | StickerPackService | StickerPackRepository | Зависимость | порт StickerPackRepository: паки/стики/установки |
| — | StickerPackService | FFmpeg (CLI-адаптер) | Зависимость | синхронно: PNG/WebP/GIF -> WebP с альфой 512x512 (GIF — анимированный) |
| — | StickerPackService | Файловое хранилище | Зависимость | webp: stickers/{uuid}.webp |
| — | StickerPackService | SystemSettingRepository | Зависимость | текущий лимит загрузки для PNG |
| — | NotificationService | ChatRepository | Зависимость | участники чата = получатели |
| — | NotificationService | NotificationRepository | Зависимость | сохранить Notification |
| — | UserRepository | Домен: User | Зависимость | JPA-маппинг домена |
| — | ChatRepository | Домен: Chat | Зависимость | JPA-маппинг домена |
| — | MessageRepository | Домен: Message | Зависимость | JPA-маппинг домена |
| — | AttachmentRepository | Домен: Attachment | Зависимость | JPA-маппинг домена |
| — | NotificationRepository | Домен: Notification | Зависимость | JPA-маппинг домена |
| — | UserRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | ChatRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | MessageRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | AttachmentRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | NotificationRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | UserSessionRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | SystemSettingRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | StickerPackRepository | PostgreSQL | Зависимость | JPA (PostgreSQL) |
| — | AuthService | Авторизация (Spring Security, JWT) | Зависимость | выпуск/ротация JWT через порт токенов |
| 6 | MessageService | RabbitMQ (очередь уведомлений) | Зависимость | публикует message.created после коммита |
| — | RabbitMQ (очередь уведомлений) | NotificationWorker | Зависимость | доставляет события воркеру |
| — | NotificationWorker | NotificationService | Зависимость | вызывает use-case уведомлений |
| — | NotificationService | EventStreamService (SSE-хаб) | Зависимость | публикует notification.created в SSE |
| — | AttachmentService | Файловое хранилище | Зависимость | порт FileStorage: put/get |
| — | UserService | Файловое хранилище | Зависимость | порт FileStorage: аватарки avatars/{uuid}, публичная отдача |
| — | UserService | Redis (кэш и статусы) | Зависимость | presence: online с TTL (ставят/снимают /api/users/me/presence) |
| — | ChatService | Redis (кэш и статусы) | Зависимость | инвалидация кэша списка чатов |
| — | AttachmentService | RabbitMQ (очередь медиа-обработки) | Зависимость | задачи: IMAGE high/сразу, AUDIO normal, VIDEO low/delayed |
| — | RabbitMQ (очередь медиа-обработки) | MediaProcessingWorker (ffmpeg) | Зависимость | доставляет задачи воркеру (если включён) |
| — | MediaProcessingWorker (ffmpeg) | FFmpeg (CLI-адаптер) | Зависимость | пережимка картинок/аудио/видео |
| — | MediaProcessingWorker (ffmpeg) | AttachmentRepository | Зависимость | processingStatus, processed* |
| — | MediaProcessingWorker (ffmpeg) | Файловое хранилище | Зависимость | чтение оригинала, запись варианта |

**Группы:**
| Группа | Вид | Состав (ID блоков) | Микросервис |
| --- | --- | --- | --- |
| Периметр: NGINX reverse proxy | группа | arch_nginx | нет |
| Адаптеры: REST-контроллеры и SSE | группа | arch_ctrl_auth, arch_ctrl_user, arch_ctrl_chat, arch_ctrl_message, arch_ctrl_attachment, arch_ctrl_events, arch_ctrl_admin, arch_ctrl_stickerpack | нет |
| Приложение (use-case сервисы) | группа | arch_svc_auth, arch_svc_user, arch_svc_chat, arch_svc_message, arch_svc_attachment, arch_svc_settings, arch_svc_stickerpack | нет |
| Домен (чистая архитектура) | группа | arch_dom_user, arch_dom_chat, arch_dom_message, arch_dom_attachment, arch_dom_notification | нет |
| Инфраструктура (порты и адаптеры) | группа | arch_repo_user, arch_repo_chat, arch_repo_message, arch_repo_attachment, arch_repo_notification, arch_repo_session, arch_repo_settings, arch_auth, arch_repo_stickerpack, arch_queue_media, arch_ffmpeg, arch_db, arch_cache, arch_queue, arch_fs | нет |
| Сервис уведомлений (отдельный процесс) | группа | arch_svc_notification, arch_worker_notification, arch_svc_events | да |
| Медиа-обработка (опциональный воркер) | группа | arch_worker_media | да |
_Группы, помеченные как микросервисы, реализуются отдельными автономными сервисами._

**Базы данных (тип и авторизация):**
| Блок | Тип СУБД | Авторизация |
| --- | --- | --- |
| PostgreSQL | PostgreSQL |  |

**Очереди (брокер сообщений):**
| Блок | Брокер |
| --- | --- |
| RabbitMQ (очередь уведомлений) | RabbitMQ |
| RabbitMQ (очередь медиа-обработки) | RabbitMQ |

**Endpoints контроллеров:**
| Контроллер | Метод | Путь | Описание |
| --- | --- | --- | --- |
| AuthController | POST | /api/auth/register | Регистрация пользователя (автоматически создаётся SELF-диалог «Избранное») |
| AuthController | POST | /api/auth/login | Вход: access JWT + refresh-token (httpOnly cookie), создаётся UserSession устройства |
| AuthController | POST | /api/auth/refresh | Ротация refresh-токена, новый access JWT; обновляется lastActivityAt сессии |
| AuthController | POST | /api/auth/logout | Выйти из аккаунта: отозвать текущую сессию, очистить cookie |
| AuthController | POST | /api/auth/logout-all | Выйти со всех устройств: отозвать все сессии пользователя |
| AuthController | GET | /api/auth/sessions | Мои активные сессии (deviceName, userAgent, ipAddress, lastActivityAt, expiresAt) |
| AuthController | DELETE | /api/auth/sessions/{sessionId} | Завершить указанную сессию (только свою). С #252 её access JWT сразу перестаёт приниматься (401), открытый SSE-поток закрывается на ближайшем heartbeat (~60 с) |
| UserController | GET | /api/users/me | Мой профиль |
| UserController | PATCH | /api/users/me | Обновить displayName и statusText (до 255 символов, без разметки и управляющих символов; пустая строка очищает статус) |
| UserController | POST | /api/users/me/password | Сменить пароль: `{currentPassword, newPassword(8..72)}` → 204. Неверный текущий — 400 `err_wrong_password` (не 401); совпадает со старым / длина — 400 `err_validation`. Остальные сеансы отзываются, текущий остаётся; после коммита @spiritus присылает уведомление (#704) |
| UserController | POST | /api/users/me/avatar | Установить аватарку (multipart; JPEG/PNG/WebP; до 10 МБ) |
| UserController | DELETE | /api/users/me/avatar | Удалить аватарку |
| UserController | POST | /api/users/me/presence | Я на переднем плане: продлить online (TTL ~150 с, клиент шлёт раз в ~60 с; #93) |
| UserController | DELETE | /api/users/me/presence | Я ушёл в фон: снять online и записать lastSeenAt (#93) |
| UserController | PUT | /api/users/me/presence/music | «Сейчас слушаю» (#334): тело {artist ≤128, title ≤256} → 204; Redis music:{userId} = «Artist — Title», TTL 60 с (клиент продлевает ~раз в 30 с), без истории. UserResponse.nowPlaying (строка/null) видит только тот, кому доступно основное фото профиля (#332), и сам владелец |
| UserController | DELETE | /api/users/me/presence/music | Снять «сейчас слушаю» (#334) → 204 |
| UserController | GET | /api/users/me/push-registrations | Мои UnifiedPush-регистрации: endpoint'ы дистрибьюторов (#11) |
| UserController | POST | /api/users/me/push-registrations | Зарегистрировать endpoint дистрибьютора (http/https, до 500 символов; максимум 10 на пользователя; идемпотентно по (user, endpoint)) (#11) |
| UserController | DELETE | /api/users/me/push-registrations/{id} | Удалить свою регистрацию (204) (#11) |
| UserController | GET | /api/public/avatars/{userId} | Публичная отдача текущей аватарки (permitAll; 404, если аватарки нет) |
| ChatController | GET | /api/public/chats/{chatId}/avatar | Публичная отдача аватарки группы/канала (#82; permitAll, 404 — нет аватарки или не GROUP/CHANNEL) |
| UserController | GET | /api/users/search | Поиск по @nickname: префикс username без учёта регистра, min 1 символ, limit 20, без себя |
| UserController | GET | /api/users/me/chat-folders | Мои папки чатов (максимум 10 на пользователя) |
| UserController | POST | /api/users/me/chat-folders | Создать папку (title до 64 символов, color, sortOrder) |
| UserController | PATCH | /api/users/me/chat-folders/{folderId} | Переименовать / перекрасить / пересортировать папку |
| UserController | DELETE | /api/users/me/chat-folders/{folderId} | Удалить папку (чаты не удаляются, остаются без папки) |
| UserController | GET | /api/users/me/contact-overrides | #333: мои имена и фото для контактов `[{userId, displayName, avatarUrl, updatedAt}]` |
| UserController | GET | /api/users/me/contacts?cursor=&limit= | #504: мои контакты (отдельная сущность `user_contacts`), сортировка по отображаемому имени (с учётом своего имени), limit 1..200 (50) → `{items: UserResponse[], nextCursor}` |
| UserController | PUT | /api/users/{userId}/contact | #504: добавить в контакты, тело необязательно `{name?}` (также ставит своё имя, как `contact/name`); идемпотентно → 204; себя — 400, нет пользователя — 404 |
| UserController | DELETE | /api/users/{userId}/contact | #504: убрать из контактов (своё имя/фото не трогает), идемпотентно → 204. `UserResponse.inContacts` — пользователь в моих контактах |
| UserController | PUT | /api/users/{userId}/contact/name | #333: своё имя для пользователя `{displayName}` (≤128; пусто — настоящее), видно только мне → UserResponse |
| UserController | POST | /api/users/{userId}/contact/avatar | #333: своё фото для пользователя (multipart `file`) → UserResponse |
| UserController | DELETE | /api/users/{userId}/contact/avatar | #333: убрать своё фото → UserResponse |
| PublicAvatarController | GET | /api/public/contact-avatars/{overrideId}/{photoId} | #333: своё фото контакта без токена (ссылка не угадывается) |
| UserController | GET | /api/users/me/privacy/avatar | #332: кто видит фото профиля — `{visibility: EVERYBODY\|NOBODY, allowUserIds, denyUserIds, allowChatIds, denyChatIds, publicPhotoUrl}` |
| UserController | PUT | /api/users/me/privacy/avatar | #332: задать: при EVERYBODY действуют deny*, при NOBODY — allow*; чаты — только свои (404), ≤ 500 исключений; рассылает `user.updated` |
| UserController | POST | /api/users/me/public-photo | #332: публичное фото (multipart `file`) — его видят те, кому основное не видно |
| UserController | DELETE | /api/users/me/public-photo | #332: удалить публичное фото |
| UserController | GET | /api/users/{userId}/photos | #331: история фото профиля `[{id, url, createdAt}]`, новые первыми (первое — текущее); #332: кому основное не видно — только публичное фото |
| UserController | DELETE | /api/users/me/photos/{photoId} | #331: удалить своё фото из истории; текущее — основным становится предыдущее → UserResponse |
| UserController | PUT | /api/users/me/photos/{photoId}/main | #331: снова сделать фото основным → UserResponse |
| PublicAvatarController | GET | /api/public/avatars/{userId}/photos/{photoId} | #331: фото по id без токена (id не угадывается; `avatarUrl` указывает сюда) |
| UserController | GET | /api/users/me/backgrounds | #318: мои фоны чатов — `[{chatId (null — общий), spec, updatedAt}]`; фоны личные |
| UserController | PUT | /api/users/me/backgrounds/{default\|chatId} | #318: задать фон `{spec}` — JSON-объект клиента ≤ 2000 символов с `type` color/gradient/image; чат — только участнику (иначе 404); рассылает `user.updated` |
| UserController | DELETE | /api/users/me/backgrounds/{default\|chatId} | #318: сбросить фон (чат — вернуть общий, default — фон темы) → 204 |
| ChatWallpaperController | PUT | /api/chats/{chatId}/wallpaper | #405: фон чата для всех участников `{spec}` (валидация как у личного фона; картинка — своя загрузка) — только OWNER/ADMIN канала или группы (иначе 403, другой тип чата — 400); рассылает `chat.updated`; в `ChatResponse.wallpaper` |
| InviteLinkController | POST | /api/chats/{chatId}/invite-links | #30: ссылка-приглашение `{expiresAt?, usageLimit?}` → 201 `InviteLinkResponse{id, token, expiresAt, usageLimit, usageCount, revoked, createdBy, createdAt}`; только OWNER группы/канала (403; DIRECT/SELF/SECRET — 400); токен 16 байт base64url, URL собирает клиент: `https://<сервер>/join/<токен>` |
| InviteLinkController | GET | /api/chats/{chatId}/invite-links | #30: список ссылок чата (OWNER) |
| InviteLinkController | DELETE | /api/chats/{chatId}/invite-links/{id} | #30: отозвать ссылку (OWNER) → 204 |
| InviteLinkController | GET | /api/invite-links/{token} | #30: превью `{chatId, type, title, avatarUrl, participantsCount, alreadyMember}`; 404 — неизвестный токен, 410 — истекла/отозвана/исчерпана; нужна авторизация |
| InviteLinkController | POST | /api/invite-links/{token}/join | #30: вступить → `ChatResponse` (группа — MEMBER, канал — SUBSCRIBER), рассылает `chat.updated`; уже участник — 200 без роста `usageCount`; 410 как у превью; лимит держит условный UPDATE |
| ChatWallpaperController | DELETE | /api/chats/{chatId}/wallpaper | #405: убрать фон чата (OWNER/ADMIN) → 204 |
| ChatWallpaperController | PUT | /api/chats/{chatId}/wallpaper/hidden | #405: `{hidden}` — участник отключает/возвращает фон чата у себя → 204; `ChatResponse.wallpaperHidden`; рассылает `user.updated` своим устройствам. Картинку фона (`GET /api/attachments/{id}/content`) отдаём участникам этого чата |
| ChatTopicController | PATCH | /api/chats/{chatId}/forum | #424: `{enabled}` — включить/выключить режим тем в GROUP (OWNER/ADMIN; участник — 403, канал/личка/SECRET — 400); при включении создаётся «General» (`general=true`); возвращает `ChatResponse` (`forum`); рассылает `chat.topics` + `chat.updated`. Выключение сохраняет темы и `topicId` сообщений, лента снова общая |
| ChatTopicController | GET | /api/chats/{chatId}/topics | #424: `[TopicResponse{id, title, iconColor, iconEmoji, general, closed, createdBy, lastMessage, unreadCount, lastMessageAt, mutedUntil}]` (#621: `mutedUntil` — личный mute темы, null — уведомления включены), General первой, затем по давности; `unreadCount` — чужие живые сообщения после max(общий `lastReadAt`, граница темы `chat_topic_reads`); не форум — 400 |
| ChatTopicController | POST | /api/chats/{chatId}/topics | #424: `{title 1..128, iconColor?, iconEmoji? ≤32}` → 201 `TopicResponse`; любой участник; рассылает `chat.topics` |
| ChatTopicController | PATCH | /api/chats/{chatId}/topics/{topicId} | #424: `{title?, iconColor?, iconEmoji?, closed?}` (null — не менять, `iconEmoji=""` очищает); автор темы и OWNER/ADMIN, прочие — 403; «General» — 400; рассылает `chat.topics` |
| ChatTopicController | PATCH | /api/chats/{chatId}/topics/{topicId}/notifications | #621: `{muted, mutedUntil?}` → 200 `TopicResponse` (с `mutedUntil`); личный mute темы, любой участник форума (General тоже); `muted=true` без даты — «навсегда» (+3650 дн.), дата в прошлом — 400, не участник — 403, нет темы — 404, не форум — 400; `muted=false` снимает. Событий не рассылает. Сервер уведомлений: сообщение в замьюченной теме → `notification.created` с `muted=true` и без пуша (объединяется с mute чата) |
| ChatTopicController | DELETE | /api/chats/{chatId}/topics/{topicId} | #424: → 204; автор темы и OWNER/ADMIN; «General» — 400. Сообщения темы удаляются мягко (`deletedAt`, `topic_id` обнуляется — FK `ON DELETE SET NULL`), закреп из темы снимается; рассылает `chat.topics` |
| ChatTopicController | POST | /api/chats/{chatId}/topics/{topicId}/read | #424: граница прочтения темы (до now) → 204; общий `lastReadAt` чата не меняется. #629: закрывает уведомления темы (General — сообщения без темы) и публикует `chat.read`; `unreadCount` форума в `GET /api/chats` и `/api/chats/{chatId}` — сумма непрочитанных по темам (граница — max(`lastReadAt`, чтение своей темы; без темы — чтение General)) |
| UserController | GET | /api/users/{userId} | Профиль пользователя |
| ChatController | POST | /api/chats | Создать чат: DIRECT (идемпотентно по паре), SECRET (только пара, E2EE), GROUP или CHANNEL (с ролями участников); SELF создаётся сам при регистрации |
| ChatController | GET | /api/chats | Мои чаты, включая SELF и CHANNEL (курсорная пагинация; в ответе своя папка и роль, отдельный счётчик непрочитанных упоминаний mentionUnreadCount — #25); DIRECT без единого сообщения в список не попадает ни у одного из участников — #57 |
| ChatController | GET | /api/chats/{chatId} | Чат и участники (аватарка, статус, online; для канала — роли и allowComments) |
| ChatController | POST | /api/chats/{chatId}/participants | #53/#572: пригласить в группу/канал — участник НЕ создаётся, ссылка `InviteLink` НЕ создаётся; в личку приглашённому уходит сообщение-карточка (`body` = название чата, `MessageResponse.invite`), PENDING-приглашение на 7 дней хранит `message_id`; повторное приглашение — новое сообщение, статус снова PENDING, у старого бабла `invite=null`; роль канала ADMIN\|SUBSCRIBER (POSTER → 400); уже участник → 409; ответ — ChatResponse без нового участника #698: если приглашаемый — бот (users.kind=BOT), карточка-приглашение не создаётся: бот добавляется участником сразу (группа — MEMBER, канал — ADMIN или SUBSCRIBER), ответ — чат с ним; у бота выключено `can_join_groups` — 403. Боту уходит `bot.update.my_chat_member` (см. ниже) |
| ChatController | POST | /api/chats/{chatId}/invite/accept | #572: принять адресное приглашение → `ChatResponse` (роль из приглашения), рассылает `chat.updated` и `message.updated` карточки; уже участник — 200 без изменений; 404 — нет приглашения для меня; 410 — отклонено/истекло/уже использовано |
| ChatController | POST | /api/chats/{chatId}/invite/decline | #572: отклонить → 204, статус DECLINED, `message.updated` карточки; 404 — нет приглашения; 409 — уже принято |
| ChatController | PATCH | /api/chats/{chatId}/participants/{userId} | Сменить роль участника (канал: OWNER/ADMIN/SUBSCRIBER; группа: OWNER/MEMBER; POSTER → 400) |
| ChatController | DELETE | /api/chats/{chatId}/participants/{userId} | Удалить участника из беседы/канала |
| ChatController | PATCH | /api/chats/{chatId}/settings | Настройки канала: allowComments (только OWNER) |
| ChatController | PATCH | /api/chats/{chatId}/profile | Описание группы/канала (#82): {description} до 255 символов, пустая строка очищает; GROUP/CHANNEL, OWNER/ADMIN; ответ — ChatResponse |
| ChatController | POST | /api/chats/{chatId}/avatar | Аватарка группы/канала (#82): multipart file, JPEG/PNG/WebP до 10 МБ; GROUP/CHANNEL, OWNER/ADMIN; ответ — ChatResponse (avatarUrl) |
| ChatController | DELETE | /api/chats/{chatId}/avatar | Удалить аватарку группы/канала (#82) |
| ChatController | PATCH | /api/chats/{chatId}/folder | Поместить чат в папку текущего пользователя (folderId или null) |
| ChatController | PATCH | /api/chats/{chatId}/notifications | Настройки уведомлений чата: muted/mutedUntil (null — навсегда), preview, sound, vibrate (#7/#85) |
| ChatController | PUT | /api/chats/{chatId}/pin | Закрепить чат у себя (закреплённые сверху списка). Не больше 10 на пользователя (#254): 11-й — 409 `err_pin_limit` (`details[0]` — лимит); повтор для уже закреплённого — 200 без изменений, порядок прежний |
| ChatController | DELETE | /api/chats/{chatId}/pin | Открепить чат |
| ChatController | PUT | /api/chats/{chatId}/pinned-messages/{messageId} | Закрепить сообщение в шапке чата (одно на чат; GROUP/CHANNEL — OWNER/ADMIN) |
| ChatController | DELETE | /api/chats/{chatId}/pinned-messages | Снять закрепление сообщения |
| ChatController | DELETE | /api/chats/{chatId}/messages | Очистить историю чата (мягко удалить все сообщения; GROUP/CHANNEL — OWNER/ADMIN) |
| ChatController | POST | /api/chats/{chatId}/leave | Выйти из группы/канала (владелец сначала передаёт владение или удаляет чат) |
| ChatController | DELETE | /api/chats/{chatId} | Удалить группу/канал (только OWNER): сообщения, файлы, уведомления, участники |
| MessageController | POST | /api/chats/{chatId}/messages | Отправить сообщение (+ attachmentIds \| stickerId; body может быть пустым при вложениях; parentMessageId — комментарий к посту канала; replyToMessageId — ответ на сообщение этого чата и той же ветки, в ответе — цитата replyTo; quoteText (≤ 1024, нужен replyToMessageId, для SECRET — 400) + quoteOffset (≥ 0, смещение в plain-тексте оригинала) — цитата фрагмента (#160), в MessageResponse приходят как есть; clientNonce — ключ идемпотентности для повторов из офлайн-очереди (#31): повтор с тем же значением возвращает уже созданное сообщение; для SECRET — шифротекст и nonce; длина body ≤ 4096 символов, для SECRET-шифротекста ≤ 24576 — иначе 400 err_validation, клиент делит длинный текст на несколько сообщений (#156); topicId — тема форума-группы (#424): без него в форуме сообщение уходит в «General» (`MessageResponse.topicId=null`), чужая тема / не форум — 400, закрытая тема — только автор темы и OWNER/ADMIN (403); contactUserId — сообщение-контакт «поделиться профилем» (#586): сервер сам ставит body = «@username», в ответе `contact` = {userId, username, displayName, avatarUrl, updatedAt, inContacts} с именем и аватаром глазами получателя (ContactOverride, приватность фото); в SECRET — 403 `contacts are not allowed in secret chats`, вместе с attachmentIds/stickerId/quoteText/parentMessageId — 400, неизвестный userId — 404; правка такого сообщения — 400; пересылка копирует контакт) |
| MessageController | POST | /api/chats/{targetChatId}/messages/forward | Переслать сообщение в другой диалог (sourceMessageId; пометка «Переслано от @nickname»; из/в секретный чат запрещено) |
| MessageController | GET | /api/chats/{chatId}/messages | История (after/before + limit); фильтр ?type=MEDIA\|LINKS\|DOCUMENTS; `?topicId=` (#424) — лента одной темы форума (id General — сообщения без темы; не форум/чужая тема — 400), без параметра — вся лента группы (совместимость); в ответе readByMe/readCount/isReadByAll |
| MessageController | GET | /api/chats/{chatId}/messages/search | Поиск по тексту сообщений в чате (?query=&cursor=&limit=; для SECRET недоступен — только локально на устройстве) |
| MessageController | POST | /api/chats/{chatId}/messages/{messageId}/callback | Нажатие inline-кнопки сообщения бота/системы (#690): `{data ≤ 64}` → 200 `{text?, showAlert, url?}` или `{}`. 403 — не участник, 404 — нет сообщения, 400 — автор не BOT/SYSTEM, у сообщения нет кнопки с таким `callback_data` или `data` длиннее 64. Обрабатывается асинхронно (поток Tomcat не держится). Автор SYSTEM — обработчик `SystemCallbackHandler` в app; автор BOT — событие `bot.update.callback_query` `{callbackId, botUserId, fromUserId, chatId, messageId, chatSeq, data, createdAt}` в RabbitMQ (очередь `bot-updates`), ответ бота приходит в очередь `bot-callback-answers` `{callbackId, text, showAlert, url}`; нет ответа за 10 с (`spiritus.bots.callback-timeout-ms`) — 200 `{}`. #715: лимит частоты на пользователя (`spiritus.bots.callback-rate-per-second` 5, `…-per-minute` 60) — сверх лимита 429 `err_rate_limited`, бот события не получает |
| InlineController | GET | /api/inline | Inline-режим «@bot запрос» (#700): query `botUsername` (с `@` или без), `q` (≤ 256, по умолчанию пусто), `offset` (≤ 64), `chatId?` → 200 `{queryId, results:[{type, id, title?, description?, previewUrl?, replyMarkup?, message?:{text, replyMarkup?}, width?, height?, caption?, fileName?, mimeType?, sizeBytes?, stickerId?}], nextOffset?, cacheTime, switchPm?:{text, startParameter}}` (NON_NULL). `type` — article \| photo \| gif \| document \| sticker; `previewUrl` — только путь на нашем сервере; текст статьи уже в RichMarkdown (отдельных entities нет). Неизвестные типы и результаты без обязательных полей сервер отбрасывает, максимум 50. Событие `bot.update.inline_query` `{queryId, botUserId, fromUserId, query, offset, chatId?, chatType?, createdAt}` в очередь `bot-updates` (как в Telegram, `chatId` передаётся только если бот — участник чата, иначе приходит лишь `chatType`); ответ бота — очередь `bot-inline-answers` `{queryId, results (внутренний формат: медиа как attachmentId/thumbAttachmentId вложений бота, sticker — stickerId), cacheTime (по умолчанию 300, максимум 3600), isPersonal, nextOffset, switchPm}`. Нет ответа за 10 с (`spiritus.bots.inline-timeout-ms`) или у бота выключен inline — 200 `{results:[]}` (при выключенном inline запрос боту не публикуется). Повтор того же запроса в пределах `cacheTime` — из кеша (при `isPersonal` ключ включает пользователя); ответ из кеша получает новый `queryId`, которого бот не видел (бот его не публиковал), и именно он уходит в `chosen_inline_result` при отправке. 404 — нет такого бота, 403 — не участник `chatId` или SECRET-чат, 400 — `q`/`offset` длиннее лимита. Обрабатывается асинхронно. #715: лимит частоты на пару пользователь+бот (`spiritus.bots.inline-rate-per-second` 10, `…-per-minute` 120) — сверх лимита 429 `err_rate_limited`, `inline_query` боту не публикуется; кеш ответов и реестр `queryId` хранятся в Redis |
| InlineController | POST | /api/inline/send | Отправить выбранный результат (#700): `{queryId, resultId ≤ 64, chatId, topicId?, replyToMessageId?}` → 201 `MessageResponse` от имени пользователя с `viaBot {id, username}`. photo/gif/document — вложение бота копируется (`Attachment.copyForMessage`), sticker — снапшот стикера (должен существовать, не быть удалённым и быть доступным боту: пак бота, публичный или установленный у бота; установка у пользователя не требуется; недоступные стикеры сервер отсеивает из ответа), article — текст и `replyMarkup`; права как у обычной отправки (канал, тема, replyTo), SECRET — 403. Боту уходит `bot.update.chosen_inline_result` `{queryId, resultId, botUserId, fromUserId, query, chatId, messageId, chatSeq, createdAt}`. Протухший/чужой `queryId` или неизвестный `resultId` — 404 (queryId живёт 10 минут, `spiritus.bots.inline-query-ttl-ms`, хранится в Redis — переживает рестарт app; если регистрация queryId в Redis не удалась, send по нему вернёт 404) |
| InlineController | GET | /api/inline/{queryId}/results/{resultId}/preview | Превью результата (#700): файл-миниатюра, фото/gif или стикер; только по живому queryId текущего пользователя, иначе 404 |
| InlineController | GET | /api/inline/bot | `username` → 200 `{botId, username, displayName, placeholder}` (#700); бот без inline или неизвестный — 404 |
| BotController | GET | /api/chats/{chatId}/bot-commands | Команды ботов-участников чата для подсказок «/» (#690): `[{botUserId, botUsername, command, description}]`; команды scope DEFAULT плюс CHAT этого чата; язык — из `Accept-Language` (основной тег), при отсутствии перевода — команда без языка; не участник — 403 |
| InternalBotController | POST | /internal/bots/{botUserId}/messages | #714: внутренний API для spiritus-bot-api (не для клиентов; nginx отдаёт `/internal/` -> 404). Заголовок `X-Spiritus-Internal-Secret` (= `BOT_INTERNAL_SECRET`): нет — 401, неверный или секрет в app не задан — 403 (JWT не нужен и не принимается). Тело `{chatId, text}` → 201 `{messageId, chatId, chatSeq, createdAt}`; логика `MessageService.sendMessage` (права, `chat_seq`, push, `message.created`; боту обратно не публикуется). Бот не участник или не может писать — 403, нет чата или бота — 404, пустой текст — 400 |
| InternalBotController | GET | /internal/bots/{botUserId}/chats/{chatId}/members/{userId} \| …/admins \| …/member-count | #698: участники чата глазами Bot API. `{userId, status}` (status: creator — OWNER, administrator — ADMIN/POSTER, member — MEMBER/SUBSCRIBER, left — не участник); `admins` — список таких (владелец первым); `member-count` — `{count}`. Бот не участник или чат SECRET — 404 |
| InternalBotController | POST \| PUT \| DELETE | /internal/bots/{botUserId}/polls \| …/messages/{id}/poll/close?chatId= \| …/messages/{id}/reaction | #749: `polls` — `{chatId, question, options[], multiple, anonymous, replyToMessageId, topicId?}` → 201 `{messageId, chatId, chatSeq, createdAt, topicThreadNum?, poll{id, question, multiple, anonymous, closed, voters, options[{text, votes}]}}` (`PollService.create`, SECRET/<2/>12 вариантов — 400); `poll/close` → `poll` (чужой/не опрос — 400); `PUT reaction` `{chatId, emoji}` и `DELETE reaction?chatId=` → 204 (`ReactionService`). События `message.reactions` как у человека. Человеческая реакция в DIRECT с ботом / в GROUP, где бот OWNER/ADMIN, уходит в RabbitMQ `bot.update.message_reaction` `{botUserId, chatId, chatType, messageId, chatSeq, userId, oldEmoji, newEmoji, createdAt}` |
| InternalBotController | POST | /internal/bots/{botUserId}/messages \| …/polls \| …/messages/copy \| …/messages/forward | #750: необязательный `topicId` (UUID темы форума) в запросе; в ответе `topicThreadNum` (Long, номер темы внутри чата; null — General/не форум, `chat_topics.thread_num`, миграция `V20270101_1`: General = 1, новые темы max+1 под блокировкой строки чата). Не форум/чужая тема — 400 (`chat is not a forum`, `topicId does not belong to this chat`), закрытая тема — 403 (`topic is closed`). `bot-updates` `MessageUpdate.threadNum` (Long, nullable). Альбом Bot API `sendMediaGroup` — один `POST …/messages` с несколькими `attachmentIds` |
| InternalBotController | POST | /internal/bots/{botUserId}/chats/{chatId}/restrictions | #752: restrictChatMember. `{userId, canSendMessages, canSendMedia, canSendPolls, canSendOther, untilDate?}` → 204; таблица `chat_restrictions` (V20270102_1, PK chat_id+user_id), полный набор прав удаляет запись; `untilDate` — как у бана (`normalizeUntil`), истёкшее снимается лениво. Бот — OWNER/ADMIN/POSTER (иначе 403 `not enough rights`), владелец — 400, админ-цель без OWNER-бота — 403, не участник — 400. Проверка `ChatRestrictionPolicy.require(chat, userId, Kind)` только в GROUP/CHANNEL после `requireWriteRight`: `MESSAGE` (текст, пересылка, отложенное, правка, реакции), `MEDIA` (вложения, голос, кружок, контакт), `POLLS`, `OTHER` (стикер, inline) → 403 `restricted: …`. `GET …/members/{userId}` возвращает `status=restricted` и `restrictions`; `ParticipantResponse.restrictions` (null или `{canSendMessages, canSendMedia, canSendPolls, canSendOther, untilDate}`); `ChatMemberUpdate.restrictions` в `chat_member` `member↔restricted`; после изменения — `chat.updated` |
| InternalBotController | POST \| DELETE \| PUT | /internal/bots/{botUserId}/chats/{chatId}/bans \| …/bans/{userId}?onlyIfBanned= \| …/pin | #748: модерация бота. `POST bans` `{userId, untilDate?}` → 204: бот — OWNER/ADMIN/POSTER группы/канала (иначе 403 `not enough rights`; не участник — 404), участник удаляется, в `chat_bans` (V20270101_2) пишется бан; `untilDate` null, раньше now+30с или позже now+366д — навсегда. Владелец чата — 400 `can't remove chat owner`, DIRECT/SELF — 400, неизвестный пользователь — 404. `DELETE bans/{userId}` → 204: снимает бан; без `onlyIfBanned` участника, который в чате, удаляет. `PUT pin` `{chatSeq}` → 204 через `ChatService.pinMessage` (`chat.updated`); группа/канал — только бот-админ, DIRECT — можно; нет сообщения — 404. `DELETE pin[?chatSeq=]` → 204: снимает закреп, если `chatSeq` не указан или совпал с текущим, иначе no-op. Забаненный: `POST /api/invite-links/{token}/join`, `POST /api/chats/{id}/invite/accept`, `POST /api/chats/{id}/participants` (владелец приглашает забаненного) → 403 `user is banned in this chat` до `untilDate` |
| InternalBotController | — | bot-updates: `edited_message`, `edited_channel_post`, `chat_member` | #748: `bot.update.edited_message` / `bot.update.edited_channel_post` — `MessageUpdate` + `editedAt` (правка человеком через `MessageService.editOwn`, после коммита; привязка к ботам — как у `message`/`channel_post`, свою правку бот не получает). `bot.update.chat_member` — `ChatMemberUpdate` `{chatId, botUserId (получатель — бот-админ чата), fromUserId, oldStatus, newStatus, createdAt, userId (чей статус изменился)}`: любое изменение членства НЕ-бота (добавление, accept, вход по ссылке, удаление, выход, роль, ban/unban); у `my_chat_member` `userId` = `botUserId` |
| MessageController | GET | /api/chats/{chatId}/messages/{postId}/comments | Комментарии к посту канала (курсорная пагинация) |
| MessageController | POST | /api/chats/{chatId}/messages/{postId}/comments/read | Отметить тред комментариев прочитанным (#83): пишет серверный маркер (user, post) → read_at, виден со всех устройств; 204, нет тела |
| ChannelCommentsController | GET | /api/chats/comment-threads | #253: строки «Комментарии канала» для каналов, где пользователь OWNER/ADMIN: `[{chatId, title, lastComment, unreadCount}]`; `lastComment` = null, если комментариев нет |
| ChannelCommentsController | GET | /api/chats/{chatId}/comments | #253: комментарии ко всем постам канала (`?cursor=&limit=`, до 100, новейшие первыми): `{items, posts, nextCursor, unreadCount}`, `posts` — посты для группировки; только OWNER/ADMIN (403), не канал — 400 |
| ChannelCommentsController | POST | /api/chats/{chatId}/comments/read | #253: отметить прочитанными комментарии под всеми постами канала (маркеры #83); только OWNER/ADMIN; 204 |
| MessageController | GET | /api/chats/{chatId}/messages/{messageId}/read-receipts | Кто прочитал сообщение (по lastReadAt участников; виден отправителю) |
| MessageController | GET | /api/chats/{chatId}/messages/{messageId} | Одно сообщение (клиент подтягивает его по SSE-событию message.updated/deleted) |
| MessageController | PATCH | /api/chats/{chatId}/messages/{messageId} | Редактировать своё сообщение (после коммита — SSE message.updated участникам) |
| MessageController | DELETE | /api/chats/{chatId}/messages/{messageId} | Мягко удалить своё сообщение (SSE message.deleted) |
| MessageController | PUT | /api/chats/{chatId}/messages/{messageId}/reaction | Поставить реакцию {emoji} — один эмодзи, заменяет прежнюю реакцию пользователя; любой участник (и подписчик канала); удалённое — 400; ответ — MessageResponse; SSE message.reactions (#9) |
| MessageController | DELETE | /api/chats/{chatId}/messages/{messageId}/reaction | Снять свою реакцию; SSE message.reactions (#9) |
| MessageController | GET | /api/chats/{chatId}/messages/{messageId}/reactions | Кто поставил реакцию (#59): [{userId, displayName, username, avatarUrl, emoji, createdAt}], свежие сверху; доступ как у чтения сообщений (участник, в канале — подписчик), чужое сообщение — 404; #404: на пост канала (без parentMessageId) — только OWNER/ADMIN, остальным 403 (реакции анонимны) |
| MessageController | POST | /api/chats/{chatId}/read | Отметить чат прочитанным до момента (двигает watermark для read-receipts; SSE chat.read) |
| MessageController | POST | /api/chats/{chatId}/typing | «Печатает…»: ничего не хранит, SSE chat.typing остальным участникам; 204 |
| AttachmentController | POST | /api/attachments | Загрузить файл (multipart/form-data; kind/durationSec для голосовых и видеосообщений; необязательный waveform для VOICE; размер — до админ-лимита, по умолчанию 4 ГБ (чанками по 512 КБ)) |
| AttachmentController | POST | /api/attachments/uploads | Старт resumable-загрузки (#84): метаданные файла → `{ uploadId, receivedSize, totalSize, status }` |
| AttachmentController | GET | /api/attachments/uploads/{uploadId} | Состояние дозагрузки: с какого смещения продолжать после обрыва |
| AttachmentController | PUT | /api/attachments/uploads/{uploadId}?offset=N | Отправить чанк (`application/octet-stream`) со смещением = receivedSize |
| AttachmentController | POST | /api/attachments/uploads/{uploadId}/complete | Завершить дозагрузку: собрать файл и создать вложение |
| AttachmentController | DELETE | /api/attachments/uploads/{uploadId} | Отменить дозагрузку |
| AttachmentController | GET | /api/attachments/{attachmentId}/content | Скачать файл (проверка прав на чат); `?variant=thumb\|preview\|original` для изображений (#84): thumb — миниатюра ~320 px, preview (по умолчанию) — оптимизированный вариант, original — исходный файл; отсутствующий вариант откатывается к следующему. Заголовок `Range: bytes=…` (одиночный: `start-end`, `start-`, `-suffix`) → **206** + `Content-Range` и `Accept-Ranges: bytes` — пауза/дозагрузка на клиенте; Range вне файла → **416** + `Content-Range: bytes */total`; невалидный/мульти-Range игнорируется (200 с `Accept-Ranges`) |
| AttachmentController | DELETE | /api/attachments/{attachmentId} | Удалить неподключённое вложение |
| EventController (SSE) | GET | /api/events/stream | Подписка SSE: notification.created; при подписке — снапшот непрочитанных (до 100): без параметра `snapshot=1` отдельными notification.created (старые клиенты), с `?snapshot=1` одним событием notification.snapshot (массив элементов того же формата, пустой не шлётся, #576); лёгкие события без записи в БД — message.updated, message.deleted, message.reactions, chat.read, chat.typing, chat.updated; message.created — только автору (его другие устройства, #48); user.updated — самому пользователю и собеседникам, chatId=null (#48). Payload {type, chatId, actorId, messageId, at} (очередь chat-events, ключи chat.# и user.#, TTL 30 с) |
| StickerPackController | GET | /api/sticker-packs | Каталог публичных стикерпаков (?search= по названию, ?kind=STICKER\|EMOJI) |
| StickerPackController | POST | /api/sticker-packs | Создать стикерпак (title до 64, description до 512; сразу установлен себе) |
| StickerPackController | GET | /api/sticker-packs/{packId} | Стикерпак со стикерами (публичный, свой или установленный) |
| StickerPackController | PATCH | /api/sticker-packs/{packId} | Изменить свой пак (title/description/previewStickerId/isPublic) |
| StickerPackController | DELETE | /api/sticker-packs/{packId} | Soft-delete своего пака (отправленные стикеры остаются) |
| StickerPackController | POST | /api/sticker-packs/{packId}/stickers | Добавить стикер: PNG/WebP/GIF -> WebP с альфой синхронно (GIF -> анимированный WebP); стикер-пак 512x512, пак EMOJI — 160x160; до 120 стикеров в паке; для смайлика (пак EMOJI): name (обязателен, 2–32, латиница/кириллица/цифры/_, уникально в паке без учёта регистра), emojis[] (обязателен, ≥1, первый основной), keywords[] (до 20); без name или emojis — 400 |
| StickerPackController | GET | /api/sticker-packs/{packId}/stickers | StickerResponse содержит rev (int, 0 по умолчанию; фоновая починка анимированных WebP ставит ≥1, #511): клиенты кладут в ключ кэша и в ?v=rev URL контента |
| StickerPackController | PATCH | /api/sticker-packs/{packId}/stickers/{stickerId} | Изменить name/emojis/keywords стикера (JSON, null = не менять; только владелец) |
| StickerPackController | DELETE | /api/sticker-packs/{packId}/stickers/{stickerId} | Убрать стикер из своего пака (уже отправленные снапшоты остаются) |
| StickerPackController | PUT | /api/sticker-packs/{packId}/stickers/order | Порядок стикеров своего пака (#603): тело {stickerIds:[uuid,...]} → 204; только владелец (403); без дублей и только неудалённые стикеры этого пака (иначе 400); не вошедшие — после, в прежнем порядке; sortOrder = 0..n-1. Новый стикер получает sortOrder = max+1 |
| StickerPackController | PUT | /api/sticker-packs/{packId}/stickers/{stickerId}/content | Заменить картинку своего стикера (#603): multipart `file`, конвертация как при добавлении (512, EMOJI 160) → StickerResponse; новый storageKey, rev+1, старый файл не удаляется (снапшоты в сообщениях остаются); только владелец |
| StickerPackController | POST | /api/sticker-packs/{packId}/install | Добавить стикерпак себе в профиль |
| StickerPackController | GET | /api/users/me/sticker-packs | Сохранённые стикерпаки моего профиля (?kind=STICKER\|EMOJI) |
| StickerPackController | PUT | /api/sticker-packs/order | Порядок установленных паков одного kind: ?kind=STICKER\|EMOJI (обязателен), тело {packIds:[uuid,...]} (без дублей, только установленные паки этого kind, иначе 400) → 204; не вошедшие в список идут после, в прежнем порядке. Новый/установленный пак встаёт в начало (#482) |
| StickerPackController | DELETE | /api/users/me/sticker-packs/{packId} | Убрать стикерпак из профиля (сам пак не удаляется) |
| StickerPackController | GET | /api/sticker-packs/{packId}/stickers/{stickerId}/content | Отдать стикер (WebP с альфой, старые — WebM) (публичный пак или свой/установленный) |
| AdminController | GET | /api/admin/settings | Текущие настройки (maxUploadSizeMb) |
| AdminController | POST | /api/admin/announce | #691: объявление от @spiritus всем людям. Тело `{text 1..4096, key 1..128}` -> `{created, recipients}`; повтор с тем же `key` — `created=false`, рассылки нет; не ADMIN — 403 |
| AdminController | PUT | /api/admin/settings | Задать максимальный размер загрузки в МБ (1–4096, по умолчанию 4096) и/или `botsCreationEnabled` (#694; оба поля необязательны, пустое тело — 400). Ответ дополнен `botsCreationEnabled` |
| AdminController | GET | /api/admin/bots | #694: боты с владельцем, страницы `?page&size` (size ≤ 100) -> `{items:[{userId,username,ownerId,ownerUsername,createdAt,revokedAt}],total,page,size}`; не ADMIN — 403 |
| AdminController | POST | /api/admin/bots/{userId}/revoke | #694: отозвать токен бота (хеш обнуляется, `revokedAt`; владелец после этого может перевыпустить токен через `/revoke` у @botfather — отзыв не блокировка бота) -> элемент списка; нет бота — 404; не ADMIN — 403 |
| ServerCertController | GET | /api/server-cert.pem | #694: публичный сертификат сервера (`application/x-pem-file`), без авторизации; не настроен — 404 |

**Контроллеры (авторизация):**
| Контроллер | Требуется авторизация |
| --- | --- |
| UserController | да |
| ChatController | да |
| MessageController | да |
| AttachmentController | да |
| EventController (SSE) | да |
| StickerPackController | да |
| AdminController | да |

**Файловые системы:**
| Блок | Путь / описание |
| --- | --- |
| Файловое хранилище | S3 (prod) / локальная папка ./data/spiritus-files (dev) |

**ДТО (поля сущностей в формате сущность.поле):**
_Нет ДТО с полями._

**Ошибки (HTTP-код и ДТО):**
_Ошибок не описано._

**Описания сервисов (инструкции для LLM):**
| Сервис | Описание |
| --- | --- |
| AuthService | Регистрация и вход: уникальность username, BCrypt-хеш пароля, выпуск и ротация JWT, сессии устройств (UserSession) и выход из аккаунта. При регистрации создаётся SELF-диалог «Избранное». |
| UserService | Профиль: displayName, статус-текст, аватарка (отдельный endpoint, FileStorage, публичная отдача), поиск по @nickname, папки чатов (до 10, серверные) и дешёвый presence (Redis TTL + lastSeenAt в БД, считается при чтении). |
| ChatService | Создание чатов 1-на-1 (идемпотентно), секретных чатов, бесед, каналов и SELF-диалога «Избранное»; управление участниками, ролями и настройками канала. |
| MessageService | Отправка (текст, вложения любого вида, стикеры, комментарии к постам, секретные E2EE-сообщения с TTL 24 часа на сервере), пересылка, поиск и фильтры, read-receipts по lastReadAt: проверка участника и права писать, привязка вложений и стикер-снапшотов, публикация события после коммита. Упоминания @ник (#25/#27): только в групповых чатах и каналах — разбор открытого текста при отправке/правке/пересылке в таблицу message_mentions (только участники чата, не автор; в DIRECT/SECRET/SELF «@ник» — обычный текст, в SECRET тело ещё и зашифровано). |
| AttachmentService | Загрузка контента: картинка, аудио, видео, голосовые и видеосообщения (до 3 минут), документы. Размер — по текущему админ-лимиту (по умолчанию 10 МБ); сохранение через порт FileStorage, метаданные с видом и длительностью; после загрузки — постановка в очередь медиа-обработки (skip для секретных шифрованных файлов). |
| AdminSettingsService | Системные настройки платформы (только ADMIN): максимальный размер загружаемого контента в МБ (по умолчанию 10). |
| StickerPackService | Стикерпаки: создание паков любыми пользователями (название, описание), загрузка PNG/WebP/GIF с синхронной конвертацией в WebP с альфой (GIF — в анимированный WebP), каталог, установка пака в профиль и снапшоты отправленных стикеров. |
| NotificationService | Отдельный процесс: по событию message.created создаёт Notification каждому участнику чата, кроме отправителя, и запрашивает SSE-доставку; payload notification.created несёт флаг mentioned (#25 — получатель упомянут в сообщении). Лёгкие события (#48): message.created рассылает только автору, chat.updated — участникам чата ∪ необязательным `recipientIds` из события (#605: удаление чата / выход, когда участников в БД уже нет; в SSE payload без `recipientIds`), user.updated — пользователю и его собеседникам по общим чатам. |
| EventStreamService (SSE-хаб) | Реестр SSE-подписок по userId (SseEmitter на устройство), heartbeat каждые ~25 c, публикация событий подписчикам. Presence не держит (#93): online ставит только клиент на переднем плане через /api/users/me/presence. При отключении последней подписки пишет User.lastSeenAt (страховка, если приложение убили). In-memory для минимальной реализации, без SSE-пушей о смене онлайна. |

**Методы сервисов:**
| Сервис | Метод | Представление | Описание / шаги |
| --- | --- | --- | --- |
| AuthService | register | текст | Проверить username/displayName/password; сохранить User c passwordHash; через ChatService создать ровно один SELF-чат («Избранное»); вернуть токены. |
| AuthService | login | текст | Проверить пароль; создать UserSession (deviceName/userAgent/ip из запроса, hash refresh-токена, expiresAt); выдать access JWT (короткий TTL, sid=sessionId) и refresh-token (httpOnly cookie). |
| AuthService | refresh | текст | Сверить refresh-token hash сессии и срок; ротировать пару, обновить lastActivityAt сессии; при reuse — отозвать все сессии пользователя. |
| AuthService | listSessions | текст | Активные сессии текущего пользователя: не отозваны и не истекли; пометить текущую (sid из токена). |
| AuthService | logout | текст | Отозвать текущую сессию (revokedAt=now) и очистить cookie. С #252 access JWT отозванной сессии не принимается: JWT-фильтр проверяет sid по `user_sessions` (кэш 30 с, сбрасывается при отзыве). |
| AuthService | logoutAll | текст | Отозвать все активные сессии пользователя разом. |
| AuthService | revokeSession | текст | Отозвать указанную сессию, только если она принадлежит текущему пользователю (иначе 404). |
| UserService | getProfile | текст | Профиль current-user или по userId; обогатить avatarUrl (публичный), statusText, online (Redis EXISTS) и lastSeenAt (БД). В БД храним чистый текст, экранирование при выводе — на клиенте. |
| UserService | updateProfile | текст | displayName и statusText: trim; статус после чистки до 255 символов; разметка HTML и управляющие символы — 400 err_validation; пустая строка очищает статус в null. |
| UserService | setAvatar | текст | Отдельный multipart endpoint: только JPEG/PNG/WebP; размер — до текущего админ-лимита maxUploadSizeMb (по умолчанию 10 МБ, 413 при превышении). Записать в FileStorage по ключу avatars/{uuid}.{ext}, в TX заменить User.avatarStorageKey; после коммита старый файл удалить best-effort. |
| UserService | deleteAvatar | текст | Очистить User.avatarStorageKey в TX; файл удалить после коммита best-effort. |
| UserService | getPublicAvatar | текст | Публичный GET без авторизации: отдать текущий файл по avatarStorageKey пользователя (404, если аватарки нет); storageKey клиенту не отдаём, только /api/public/avatars/{userId}. |
| UserService | searchByNickname | текст | Поиск по @nickname = username: срезать ведущий '@', префиксное совпадение без учёта регистра (lower(username) LIKE nick%, спецсимволы экранируются), min 1 символ, limit 20, текущего пользователя исключить; ответ — профили с аватаркой, статусом и онлайном. |
| UserService | manageChatFolders | текст | Папки чатов текущего пользователя (серверные, видны на всех устройствах): создать/переименовать/перекрасить/пересортировать; жёсткий лимит — максимум 10 папок на пользователя (11-я — 400). При удалении папки чаты не трогаем, только снимаем назначение. |
| UserService | assignChatToFolder | текст | Поместить свой чат в папку или убрать из неё: PATCH /api/chats/{chatId}/folder {folderId\|null}; чат должен быть у текущего пользователя, папка — его собственная; пишем в ChatParticipant.chatFolderId (у одного чата одна папка у пользователя). |
| UserService | touchPresence | текст | Дешёвый online: ключ presence:{userId} в Redis с TTL ~150 с; продлевает клиент на переднем плане (POST /api/users/me/presence) раз в ~60 с. clearPresence (#93): DELETE /api/users/me/presence — снять ключ и записать lastSeenAt=now в БД; фоновый SSE-демон presence не держит. |
| ChatService | createSelfChat | текст | Вызывается при регистрации: создать ровно один SELF-чат пользователя («Избранное», диалог с самим собой); удалить/покинуть/добавить участников в него нельзя. |
| ChatService | createDirectChat | текст | Найти DIRECT-чат по отсортированной паре userId; если нет — создать и добавить двух участников (OWNER/MEMBER). |
| ChatService | createGroupChat | текст | Создать GROUP-чат: title, создатель + участники, все с ролью MEMBER, создатель — OWNER. |
| ChatService | createSecretChat | текст | Создать SECRET-чат строго на двоих (E2EE): сообщения только шифротекстом, сервер хранит их 24 часа (expiresAt у каждого сообщения), дальше — только копии на устройствах; состав неизменяем, пересылка запрещена. |
| ChatService | createChannel | текст | Создать CHANNEL: владелец OWNER; указанные пользователи — ADMIN (могут писать; posterIds от старых клиентов тоже ADMIN), остальные — SUBSCRIBER (только чтение); allowComments по умолчанию true. |
| ChatService | manageParticipants | текст | GROUP: только OWNER добавляет/удаляет. CHANNEL: только OWNER добавляет участников и приглашает (#53) и меняет роли OWNER/ADMIN/SUBSCRIBER (понизить последнего OWNER нельзя). В DIRECT, SELF и SECRET состав неизменяем. |
| ChatService | updateChannelSettings | текст | Только OWNER канала: менять allowComments (разрешить/запретить комментарии подписчиков). |
| ChatService | listMyChats | текст | Чаты текущего пользователя (включая SELF, CHANNEL и SECRET) с последним сообщением, счётчиком непрочитанных, своей ролью и своей папкой; участники обогащаются аватаркой, статусом и онлайном (online/lastSeenAt считаются при чтении); для SECRET последнее сообщение — без текста (шифротекст не отдаём как превью). Последнее сообщение — последнее **неудалённое** (#262): удалённые в превью не попадают; удалены все — `lastMessage` пустой. |
| MessageService | sendMessage | блок-схема | 7 шаг(ов) — см. ниже |
| MessageService | sendStickerMessage | текст | Отправка стикера: в запросе stickerId (вместо attachmentIds) — StickerPackService.resolveStickerForSending проверяет, что пак установлен/свой/публичный, и создаёт Attachment kind=STICKER со снапшотом storageKey/stickerId/stickerPackId; в ответе — stickerpack:{packId}. В SECRET-чат стикеры запрещены. |
| MessageService | forwardMessage | текст | Участник обоих чатов; в канал можно переслать только если есть право писать; из/в SECRET-чат пересылка запрещена (403). Новое сообщение в целевом чате: текст и вложения скопированы (метаданные новые, файлы те же storageKey; стикер-снапшот сохраняется), forwardedFromMessageId/UserId и снапшот forwardedFromNickname автора оригинала — UI показывает «Переслано от @nickname». Копия независима от оригинала. |
| MessageService | getHistory | текст | Курсорная пагинация истории (before/after + limit), только для участника чата; для канала подписчик читает без права писать. Каждое сообщение обогащаем read-полями (см. getReadReceipts). |
| MessageService | searchMessages | текст | Поиск по тексту сообщений внутри чата: подстрока без учёта регистра по body, только для участника, курсорная пагинация. Для SECRET серверный поиск недоступен (400) — текст шифрован, поиск только локально на устройстве. |
| MessageService | listByKind | текст | Отбор в чате по вкладкам: MEDIA (IMAGE/VIDEO/VOICE/VIDEO_MESSAGE/AUDIO/STICKER-вложения), LINKS (URL в тексте; для SECRET недоступен) и DOCUMENTS (прочие файлы); сортировка как в истории (курсор по createdAt). |
| MessageService | getReadReceipts | текст | Read-receipts без новой таблицы: по ChatParticipant.lastReadAt участников — readByMe (мой lastReadAt >= createdAt), readCount (сколько других прочитали), isReadByAll (в 1-на-1 прочитал собеседник, в группе — все остальные). Список прочитавших/непрочитавших виден отправителю; POST .../read только двигает watermark. |
| MessageService | cleanupExpiredSecretMessages | текст | По расписанию (~раз в минуту): найти SECRET-сообщения с expiresAt <= now, удалить строки и их зашифрованные файлы из FileStorage; устройствам ничего не сообщаем — копии остаются только на устройствах, на новое устройство старше 24 ч история не приедет. |
| MessageService | listComments | текст | Комментарии к посту канала: сообщения с parentMessageId=postId в том же чате; писать комментарий может участник канала, если allowComments=true. |
| MessageService | markCommentsRead / unreadCommentsByPostIds | текст | (#83) Маркер прочтения треда комментариев на сервере (одна строка на пару пост+пользователь, read_at двигается только вперёд; только участник чата, иначе 403/404). unreadCommentsByPostIds считает непрочитанные комментарии под постами батч-запросами: без маркера — все чужие не удалённые, с маркером — созданные позже read_at; результат — MessageResponse.unreadCommentCount в ленте (в превью списка чатов 0). |
| MessageService | listCommentThreads / listChannelComments / markChannelCommentsRead | текст | (#253) Общая лента «Комментарии канала» для OWNER/ADMIN: сводки по каналам, комментарии всех постов с курсором createdAt+id и самими постами, отметка прочтения сразу по всему каналу. Всё батч-запросами, новых таблиц нет. |
| MessageService | editOrDeleteOwn | текст | Редактировать/мягко удалять только свои сообщения; deletedAt, body очищается при отдаче. |
| MessageService | markRead | текст | Обновить ChatParticipant.lastReadAt = now (или lastReadMessageId), идемпотентно. |
| AttachmentService | upload | текст | Определить Attachment.kind по content-type (IMAGE/AUDIO/VIDEO/DOCUMENT) или заявленному kind для VOICE/VIDEO_MESSAGE (kind=STICKER через этот endpoint запрещён — стикеры идут через StickerPackService); для голосовых и видеосообщений обязательна durationSec (≥1 с, 400 без неё), у VOICE верхнего лимита нет (запись без лимита по времени), у VIDEO_MESSAGE — ≤180 с; размер сверить с админ-лимитом maxUploadSizeMb (413). Записать файл по storageKey; создать Attachment(messageId=null, kind, durationSec, processingStatus=QUEUED) и поставить задачу в очередь media-processing с приоритетом по виду (IMAGE — сразу, AUDIO — обычно, VIDEO — отложенно); для SECRET-вложений processingStatus=SKIPPED (шифротекст не пережмаем). |
| AttachmentService | claimForMessage | текст | При отправке сообщения: вложения принадлежат отправителю, ещё не присоединены; проставить messageId. |
| AttachmentService | getContent | текст | Отдать файл, только если текущий пользователь — участник чата сообщения (для канала — подписчик). |
| AdminSettingsService | getSettings | текст | Текущие настройки: maxUploadSizeMb из system_settings (если строки ещё нет — дефолт 10). |
| AdminSettingsService | updateUploadLimit | текст | Только ADMIN: задать maxUploadSizeMb в диапазоне 1–100, сохранить с updatedBy/updatedAt; применяется к новым загрузкам (вложения и аватарки), уже загруженное не трогаем. |
| StickerPackService | createPack | текст | Любой авторизованный: title до 64, description до 512, isPublic (по умолчанию true); владелец автоматически устанавливает пак себе (UserStickerPack). |
| StickerPackService | updatePack | текст | Только владелец: title/description/previewStickerId/isPublic; preview-стикер должен принадлежать этому паку. |
| StickerPackService | deletePack | текст | Только владелец, soft-delete (deletedAt): пак пропадает из каталога и установленных библиотек, но файлы стикеров, уже отправленных в сообщения, не удаляем (снапшоты Attachment). |
| StickerPackService | addSticker | текст | Только владелец пака: принять PNG/WebP (сигнатура/content-type, размер по админ-лимиту), синхронно сконвертировать ffmpeg'ом в WebP 512x512 с альфой (ресайз/паддинг), записать stickers/{uuid}.webp, создать Sticker (emoji/тег опционально, sortOrder); лимит 120 стикеров в паке; оригинал PNG не храним; первый стикер становится превью. |
| StickerPackService | searchPacks | текст | Каталог: публичные неудалённые паки по названию (поиск), свои — всегда; обогатить stickerCount и флагом установленного. |
| StickerPackService | installPack | текст | Добавить пак в профиль (UserStickerPack, уникальная пара user+pack): публичный пак — любому, иначе только владельцу; повторная установка идемпотентна. |
| StickerPackService | uninstallAndListMine | текст | Снять пак из профиля (не удаляет сам пак) и список сохранённых стикерпаков текущего пользователя (неудалённые, сортировка по sortOrder/addedAt). |
| StickerPackService | resolveStickerForSending | текст | Для отправки в сообщении: стикер существует, пак не удалён, пак свой или установлен у отправителя; вернуть снапшот (storageKey/stickerId/stickerPackId) для Attachment kind=STICKER. |
| StickerPackService | getStickerContent | текст | Отдать файл стикера: публичный пак — любому авторизованному, приватный — владельцу и тем, у кого установлен. |
| NotificationService | onMessageCreated | текст | Получатели: участники чата минус senderId; создать Notification(isRead=false) на каждого. |
| NotificationService | dispatch | текст | Опубликовать notification в EventStreamService для онлайн-получателей; офлайн получат при следующем заходе. |
| EventStreamService (SSE-хаб) | subscribe | текст | Открыть SseEmitter по GET /api/events/stream для текущего пользователя; сразу отправить heartbeat/снимок непрочитанных. Presence не трогает (#93). |
| EventStreamService (SSE-хаб) | publish | текст | Разослать событие всем подпискам userId; недоступные emitter'ы удалить. |
| EventStreamService (SSE-хаб) | heartbeat | текст | Каждые ~60 с слать SSE-комментарий, чтобы соединение не рвалось. Presence больше не продлевает (#93) — это делает клиент на переднем плане; на disconnect последней подписки пишет lastSeenAt=now в БД как страховку. |

Блок-схема метода «sendMessage» (сервис «MessageService»):

```mermaid
flowchart TD
  s0(["POST /api/chats/{chatId}/messages"])
  s1[/"Message: Message: body|stickerId|attachmentIds[], chatId; для SECRET — шифротекст и nonce"/]
  s2{"Участник чата и есть право писать (канал: OWNER/ADMIN/POSTER) или комментировать?"}
  s3["403 Forbidden (err_forbidden)"]
  s4["В TX: сохранить Message (parentId — комментарий; stickerId — снапшот стикера; SECRET — шифротекст + expiresAt=+24ч; body может быть пустым при вложениях), привязать вложения, обновить Chat.updatedAt"]
  s5["После коммита TX: опубликовать message.created в RabbitMQ"]
  s6(["201 MessageResponse"])
  s0 --> s1
  s1 --> s2
  s2 -->|нет| s3
  s2 -->|да| s4
  s4 --> s5
  s5 --> s6
```

**Сценарии (шаги и ветки):**

_Сценариев нет._

### Схема БД (таблицы и внешние ключи)

#### Таблица: users

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| username | varchar(64) | NOT NULL |  |
| display_name | varchar(128) | NOT NULL |  |
| password_hash | text | NOT NULL |  |
| role | varchar(16) | NOT NULL |  |
| avatar_storage_key | text |  |  |
| status_text | varchar(255) |  |  |
| last_seen_at | timestamptz |  |  |
| created_at | timestamptz | NOT NULL |  |
| updated_at | timestamptz | NOT NULL |  |

#### Таблица: user_sessions

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| user_id | uuid | NOT NULL | users.id |
| device_name | varchar(128) |  |  |
| user_agent | varchar(255) |  |  |
| ip_address | varchar(45) |  |  |
| refresh_token_hash | text | NOT NULL |  |
| last_activity_at | timestamptz | NOT NULL |  |
| expires_at | timestamptz | NOT NULL |  |
| revoked_at | timestamptz |  |  |
| created_at | timestamptz | NOT NULL |  |

#### Таблица: chats

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| type | varchar(16) | NOT NULL |  |
| title | varchar(255) |  |  |
| allow_comments | boolean | NOT NULL |  |
| created_by | uuid | NOT NULL | users.id |
| created_at | timestamptz | NOT NULL |  |
| updated_at | timestamptz | NOT NULL |  |

#### Таблица: chat_participants

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| chat_id | uuid | NOT NULL | chats.id |
| user_id | uuid | NOT NULL | users.id |
| role | varchar(16) | NOT NULL |  |
| chat_folder_id | uuid |  | chat_folders.id |
| joined_at | timestamptz | NOT NULL |  |
| last_read_at | timestamptz |  |  |
| muted_until | timestamptz |  |  |
| pinned_at | timestamptz |  |  |
| notify_preview | boolean | NOT NULL |  |
| notify_sound | boolean | NOT NULL |  |
| notify_vibrate | boolean | NOT NULL |  |

#### Таблица: pinned_messages

Одно закреплённое сообщение на чат (#7): показывается в шапке чата.

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| chat_id | uuid | PK, NOT NULL | chats.id |
| message_id | uuid | NOT NULL | messages.id |
| pinned_by | uuid | NOT NULL | users.id |
| pinned_at | timestamptz | NOT NULL |  |

#### Таблица: messages

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| chat_id | uuid | NOT NULL | chats.id |
| sender_id | uuid | NOT NULL | users.id |
| body | text |  |  |
| parent_message_id | uuid |  | messages.id |
| forwarded_from_message_id | uuid |  | messages.id |
| forwarded_from_user_id | uuid |  | users.id |
| forwarded_from_nickname | varchar(64) |  |  |
| nonce | text |  |  |
| expires_at | timestamptz |  |  |
| created_at | timestamptz | NOT NULL |  |
| edited_at | timestamptz |  |  |
| deleted_at | timestamptz |  |  |

#### Таблица: attachments

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| message_id | uuid |  | messages.id |
| uploader_id | uuid | NOT NULL | users.id |
| kind | varchar(24) | NOT NULL |  |
| file_name | varchar(255) | NOT NULL |  |
| content_type | varchar(128) | NOT NULL |  |
| size_bytes | bigint | NOT NULL |  |
| duration_sec | integer |  |  |
| sticker_id | uuid |  | stickers.id |
| sticker_pack_id | uuid |  | sticker_packs.id |
| processing_status | varchar(16) | NOT NULL |  |
| processed_storage_key | text |  |  |
| processed_content_type | varchar(128) |  |  |
| processed_size_bytes | bigint |  |  |
| thumb_storage_key | text |  |  |
| thumb_content_type | varchar(128) |  |  |
| thumb_size_bytes | bigint |  |  |
| storage_key | text | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |

#### Таблица: upload_sessions

Сессии resumable-загрузки (#84): чанки копятся во временном файле на сервере, при complete файл уходит в хранилище.

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| user_id | uuid | NOT NULL | users.id |
| file_name | varchar(255) | NOT NULL |  |
| content_type | varchar(128) | NOT NULL |  |
| kind | varchar(24) |  |  |
| duration_sec | integer |  |  |
| waveform | varchar(255) |  |  |
| total_size | bigint | NOT NULL |  |
| received_size | bigint | NOT NULL |  |
| temp_file | varchar(512) | NOT NULL |  |
| status | varchar(16) | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |
| updated_at | timestamptz | NOT NULL |  |

#### Таблица: chat_folders

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| user_id | uuid | NOT NULL | users.id |
| title | varchar(64) | NOT NULL |  |
| color | varchar(16) |  |  |
| sort_order | integer | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |
| updated_at | timestamptz | NOT NULL |  |

#### Таблица: system_settings

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| key | varchar(64) | NOT NULL |  |
| max_upload_size_mb | integer | NOT NULL |  |
| updated_by | uuid |  | users.id |
| updated_at | timestamptz | NOT NULL |  |

#### Таблица: notifications

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| recipient_id | uuid | NOT NULL | users.id |
| chat_id | uuid | NOT NULL | chats.id |
| message_id | uuid |  | messages.id |
| type | varchar(32) | NOT NULL |  |
| is_read | boolean | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |

#### Таблица: sticker_packs

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| owner_id | uuid | NOT NULL | users.id |
| title | varchar(64) | NOT NULL |  |
| description | varchar(512) |  |  |
| preview_sticker_id | uuid |  | stickers.id |
| is_public | boolean | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |
| updated_at | timestamptz | NOT NULL |  |
| deleted_at | timestamptz |  |  |

#### Таблица: stickers

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| pack_id | uuid | NOT NULL | sticker_packs.id |
| storage_key | text | NOT NULL |  |
| content_type | varchar(128) | NOT NULL |  |
| size_bytes | bigint | NOT NULL |  |
| width | integer | NOT NULL |  |
| height | integer | NOT NULL |  |
| emoji | varchar(32) |  |  |
| name | varchar(32) |  |  |
| emojis | varchar(1024) |  |  |
| keywords | varchar(1024) |  |  |
| sort_order | integer | NOT NULL |  |
| created_at | timestamptz | NOT NULL |  |
| deleted_at | timestamptz |  |  |

#### Таблица: user_sticker_packs

| Колонка | Тип | Ограничения | Внешний ключ |
| --- | --- | --- | --- |
| id | uuid | PK, NOT NULL |  |
| user_id | uuid | NOT NULL | users.id |
| pack_id | uuid | NOT NULL | sticker_packs.id |
| sort_order | integer | NOT NULL |  |
| added_at | timestamptz | NOT NULL |  |

**Внешние ключи (связи таблиц):**
| Из таблицы | В таблицу | Колонки |
| --- | --- | --- |
| user_sessions | users | user_id -> users.id |
| chats | users | created_by -> users.id |
| chat_participants | chats | chat_id -> chats.id |
| chat_participants | users | user_id -> users.id |
| messages | chats | chat_id -> chats.id |
| messages | users | sender_id -> users.id |
| attachments | messages | message_id -> messages.id (nullable) |
| attachments | users | uploader_id -> users.id |
| notifications | users | recipient_id -> users.id |
| notifications | chats | chat_id -> chats.id |
| notifications | messages | message_id -> messages.id (nullable) |
| chat_participants | chat_folders | chat_folder_id -> chat_folders.id (nullable) |
| upload_sessions | users | user_id -> users.id |
| pinned_messages | chats | chat_id -> chats.id |
| pinned_messages | messages | message_id -> messages.id |
| pinned_messages | users | pinned_by -> users.id |
| chat_folders | users | user_id -> users.id |
| system_settings | users | updated_by -> users.id |
| messages | messages | parent_message_id -> messages.id (комментарий) |
| messages | messages | forwarded_from_message_id -> messages.id (оригинал) |
| messages | users | forwarded_from_user_id -> users.id |
| sticker_packs | users | owner_id -> users.id |
| sticker_packs | stickers | preview_sticker_id -> stickers.id (deferrable) |
| stickers | sticker_packs | pack_id -> sticker_packs.id |
| attachments | stickers | sticker_id -> stickers.id (снапшот) |
| attachments | sticker_packs | sticker_pack_id -> sticker_packs.id (снапшот) |
| user_sticker_packs | users | user_id -> users.id |
| user_sticker_packs | sticker_packs | pack_id -> sticker_packs.id |

## 4. Сущности (доменная модель)

### Сущность: User

**Поля:**
| Поле | Тип |
| --- | --- |
| kind | USER \| BOT \| SYSTEM (колонка kind, #690, default USER; BOT — username оканчивается на «bot», регистрация обычных имён на «bot» без учёта регистра — 400 `username ending with "bot" is reserved for bots`; у BOT/SYSTEM нет присутствия/lastSeenAt, они не попадают в префиксный поиск (бот находится по точному username), в контакты и звонки (403)). В UserResponse/ParticipantResponse/ContactInfo: `kind`, `isBot`, `isSystem`. #710: `botDescription` (UserResponse/ParticipantResponse) — описание бота из /setdescription для карточки «Начать»; null у людей, SYSTEM, ботов без описания; в поиске и контактах всегда null (чтобы не было N+1); в списке чатов описания грузятся одним IN-запросом |
| tgNum | BIGINT UNIQUE NOT NULL (колонка tg_num, #690: числовой id из последовательности users_tg_num_seq, выдаётся один раз при создании; в API пока не отдаётся) |
| id | UUID |
| username | String |
| displayName | String |
| passwordHash | String |
| role | SystemRole (USER\|ADMIN) |
| avatarStorageKey | String |
| statusText | String |
| lastSeenAt | Instant |
| createdAt | Instant |
| updatedAt | Instant |

### Сущность: UserSession

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| userId | UUID |
| deviceName | String |
| userAgent | String |
| ipAddress | String |
| refreshTokenHash | String |
| lastActivityAt | Instant |
| expiresAt | Instant |
| revokedAt | Instant |
| createdAt | Instant |

### Сущность: Chat

**Поля:**
| Поле | Тип |
| --- | --- |
| tgNum | BIGINT UNIQUE NOT NULL (колонка tg_num, #690: числовой id из chats_tg_num_seq; для GROUP/CHANNEL во внешнем представлении `-(1_000_000_000_000 + tg_num)`, см. TgIdService) |
| messageSeq | BIGINT NOT NULL DEFAULT 0 (колонка message_seq, #690: счётчик сообщений чата; растёт на 1 при каждом новом сообщении) |
| id | UUID |
| type | ChatType (DIRECT\|GROUP\|SELF\|CHANNEL\|SECRET) |
| title | String |
| allowComments | Boolean |
| forum | Boolean (колонка is_forum, #424: GROUP в режиме тем; по умолчанию false) |
| createdBy | UUID |
| createdAt | Instant |
| updatedAt | Instant |

### Сущность: ChatParticipant

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| chatId | UUID |
| userId | UUID |
| role | ParticipantRole (OWNER\|ADMIN\|POSTER\|MEMBER\|SUBSCRIBER) |
| chatFolderId | UUID |
| joinedAt | Instant |
| lastReadAt | Instant |

### Сущность: Message

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| chatId | UUID |
| senderId | UUID |
| body | String |
| parentMessageId | UUID |
| forwardedFromMessageId | UUID |
| forwardedFromUserId | UUID |
| forwardedFromNickname | String |
| nonce | String |
| expiresAt | Instant |
| createdAt | Instant |
| editedAt | Instant |
| deletedAt | Instant |
| replyToMessageId | UUID (ответ на сообщение, #8; null, если цель физически удалена) |
| quoteText | TEXT NULL (колонка quote_text, #160: цитата фрагмента чужого сообщения; не для SECRET) |
| quoteOffset | INT NULL (колонка quote_offset: смещение фрагмента в plain-тексте оригинала) |
| topicId | UUID NULL (колонка topic_id, #424: тема форума, FK `chat_topics` ON DELETE SET NULL; null — «General» и все сообщения обычных чатов) |
| contactUserId | UUID NULL (колонка contact_user_id, #586: сообщение-контакт, FK `users` ON DELETE SET NULL; body — запасной текст «@username») |
| chatSeq | BIGINT NOT NULL (колонка chat_seq, #690: сквозной номер сообщения в чате 1, 2, 3 … из chats.message_seq; UNIQUE(chat_id, chat_seq); не меняется при правке; в MessageResponse.chatSeq) |
| viaBotId | UUID NULL, FK `users` ON DELETE SET NULL (колонка via_bot_id, #700: бот, через чей inline-результат человек отправил сообщение «via @bot»; в MessageResponse.viaBot `{id, username}` или null; callback-кнопки такого сообщения уходят этому боту, а не автору) |
| replyMarkup | TEXT NULL (колонка reply_markup, #690: JSON разметки кнопок как есть — `{"inline_keyboard":[[{"text","callback_data"\|"url"\|"copy_text":{"text"}}]]}`, `{"keyboard":[[{"text"}]],"resize_keyboard","one_time_keyboard","input_field_placeholder"}`, `{"remove_keyboard":true}`, `{"force_reply":true,"input_field_placeholder"}`; неизвестные поля сохраняются; ставит только серверный код BOT/SYSTEM, `SendMessageRequest` его не принимает; в MessageResponse.replyMarkup — JSON-объект или null) |

### Сущность: Bot (#690)

**Поля:**
| Поле | Тип |
| --- | --- |
| userId | UUID PK, FK `users` (kind=BOT, username оканчивается на «bot») |
| ownerId | UUID NULL, FK `users` ON DELETE SET NULL (null — системный бот) |
| tokenHash | TEXT NULL (токен хранится только хешем) |
| description | VARCHAR(512) NULL |
| inlineEnabled | BOOLEAN NOT NULL DEFAULT FALSE (колонка inline_enabled, #700: бот отвечает на inline-запросы «@bot запрос») |
| inlinePlaceholder | VARCHAR(64) NULL (колонка inline_placeholder, #700: подсказка в поле ввода при выбранном inline-боте) |
| createdAt / updatedAt | Instant |

Таблица `bots`. API управления ботами — в следующих задачах эпика #689; сейчас — домен `Bot` и порт `BotRepository`.

### Сущность: BotCommand (#690)

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID PK |
| botUserId | UUID, FK `bots` ON DELETE CASCADE |
| scope | DEFAULT \| CHAT (CHAT требует chatId) |
| chatId | UUID NULL, FK `chats` ON DELETE CASCADE |
| language | VARCHAR(8) NULL (основной языковой тег; null — запасной вариант для любого языка) |
| command | VARCHAR(32), `[a-z0-9_]{1,32}` |
| description | VARCHAR(256) |

Таблица `bot_commands`; отдаётся через `GET /api/chats/{chatId}/bot-commands`.

### Сущность: MessageReaction (#9)

Таблица `message_reactions` (V8): одна реакция на пользователя на сообщение (UNIQUE message_id + user_id), каскадно удаляется вместе с сообщением. В `MessageResponse.reactions` — сводка `[{emoji, count, mine, userIds}]`, по убыванию count; у удалённого сообщения пусто. #408: `userIds` — кто поставил (≤ 3, свежие первыми), только если на сообщении всего ≤ 3 поставивших и это не пост канала; иначе пусто (клиент показывает число). Событие `message.reactions` на пост канала несёт `actorId` автора поста, а не поставившего (анонимность, #404). Кто поставил (#59): `GET …/messages/{messageId}/reactions` — `ReactionUserResponse {userId, displayName, username, avatarUrl, emoji, createdAt}`, свежие сверху; удалённых пользователей пропускает.

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| messageId | UUID |
| userId | UUID |
| emoji | String (1..16 символов, без обычного текста) |
| createdAt | Instant |

### Сущность: PostCommentRead (#83)

Таблица `post_comment_reads` (V12): отметка «тред комментариев под постом прочитан». Одна строка на пару (post_id, user_id) (UNIQUE), read_at — момент последнего открытия треда; маркер двигается только вперёд. Число непрочитанных считается батч-запросами в `MessageResponse.unreadCommentCount` (Long, 0 — показываем прежнее общее commentCount). Удаление поста уносит отметки (FK ON DELETE CASCADE).

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| postId | UUID (FK messages, CASCADE) |
| userId | UUID (FK users) |
| readAt | Instant |

### Сущность: MessageSendDedup (#31)

Таблица `message_send_dedup` (миграция V20261219_1): ключ идемпотентности очереди исходящих клиента. Клиент генерирует `clientNonce` при постановке сообщения в очередь; повтор после таймаута/обрыва сети с тем же ключом (UNIQUE sender_id + chat_id + client_nonce) возвращает уже созданное сообщение вместо дубля. Поле `nonce` в `messages` не используется — это крипто-IV для SECRET. Каскадно удаляется вместе с чатом и сообщением.

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| senderId | UUID (FK users) |
| chatId | UUID (FK chats, CASCADE) |
| clientNonce | String (ключ идемпотентности, #31) |
| messageId | UUID (FK messages, CASCADE) |
| createdAt | Instant |

### Сущность: Attachment

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| messageId | UUID |
| uploaderId | UUID |
| kind | AttachmentKind (IMAGE\|AUDIO\|VIDEO\|VOICE\|VIDEO_MESSAGE\|DOCUMENT\|STICKER) |
| fileName | String |
| contentType | String |
| sizeBytes | Long |
| durationSec | Integer |
| waveform | String (base64, ≤100 байт, только VOICE) |
| stickerId | UUID |
| stickerPackId | UUID |
| processingStatus | String |
| processedStorageKey | String |
| processedContentType | String |
| processedSizeBytes | Long |
| storageKey | String |
| createdAt | Instant |

### Сущность: ChatFolder

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| userId | UUID |
| title | String |
| color | String |
| sortOrder | Integer |
| createdAt | Instant |
| updatedAt | Instant |

### Сущность: SystemSetting

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| key | String |
| maxUploadSizeMb | Integer |
| updatedBy | UUID |
| updatedAt | Instant |

### Сущность: StickerPack

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| ownerId | UUID |
| title | String |
| description | String |
| previewStickerId | UUID |
| isPublic | Boolean |
| createdAt | Instant |
| updatedAt | Instant |
| deletedAt | Instant |

### Сущность: Sticker

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| packId | UUID |
| storageKey | String |
| contentType | String |
| sizeBytes | Long |
| width | Integer |
| height | Integer |
| emoji | String |
| sortOrder | Integer |
| createdAt | Instant |
| deletedAt | Instant |

### Сущность: UserStickerPack

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| userId | UUID |
| packId | UUID |
| sortOrder | Integer |
| addedAt | Instant |

### Сущность: Notification

**Поля:**
| Поле | Тип |
| --- | --- |
| id | UUID |
| recipientId | UUID |
| chatId | UUID |
| messageId | UUID |
| type | String |
| isRead | Boolean |
| createdAt | Instant |

**Связи между сущностями:**
| Сущность | Сущность | Кардинальность | Метка |
| --- | --- | --- | --- |
| User | UserSession | 1:N | активные сессии пользователя |
| User | ChatFolder | 1:N | папки чатов пользователя (макс. 10) |
| ChatFolder | ChatParticipant | 1:N | чаты, разложенные по папке |
| User | ChatParticipant | 1:N | участие в чатах |
| Chat | ChatParticipant | 1:N | участники чата |
| Chat | Message | 1:N | сообщения чата |
| User | Message | 1:N | автор сообщений |
| Message | Attachment | 1:N | вложения сообщения |
| User | Attachment | 1:N | загрузил вложения |
| User | Notification | 1:N | получатель уведомлений |
| Chat | Notification | 1:N | уведомления чата |
| Message | Notification | 1:N | уведомления о сообщении |
| Message | Message | 1:N | комментарии к посту |
| Message | Message | 1:N | пересылки оригинала |
| User | SystemSetting | 1:N | кто менял настройки (updatedBy) |
| User | StickerPack | 1:N | авторские стикерпаки |
| StickerPack | Sticker | 1:N | стикеры пака (макс. 120) |
| StickerPack | Sticker | 1:1 | превью пака |
| User | UserStickerPack | 1:N | установленные стикерпаки (профиль) |
| StickerPack | UserStickerPack | 1:N | установлен пользователями |
| Sticker | Attachment | 1:N | отправленные стикеры (снапшоты) |
| StickerPack | Attachment | 1:N | отправленные стикеры пака |

## 5. Тесты и генерация артефактов

- **Тестовый фреймворк:** JUnit 5
- **Юнит-тесты:** да
- **Интеграционные тесты:** да
- **Контрактные тесты:** нет

### Генерация артефактов
_Генерация артефактов не требуется._

## 6. Методы аутентификации

| Блок | Метод |
| --- | --- |
| Авторизация (Spring Security, JWT) | JWT |

## 7. История изменений

- 2026-12-31 — #700 (эпик #689): контракт inline-режима ботов. bots.inline_enabled/inline_placeholder, messages.via_bot_id, MessageResponse.viaBot; GET /api/inline, POST /api/inline/send, GET /api/inline/{queryId}/results/{resultId}/preview, GET /api/inline/bot; события bot.update.inline_query / chosen_inline_result, очередь bot-inline-answers; callback на сообщении «via @bot» уходит via-боту. Миграция V20261231_6.
- 2027-01-01 — #698 (эпик #689, срез B1): бот в группе и канале. Событие `bot.update.message` теперь и для групп (`MessageUpdate.chatType`=GROUP, `replyToSenderId`; фильтр privacy mode в `BotUpdateRouting`), новые `bot.update.channel_post` (тот же формат, chatType=CHANNEL) и `bot.update.my_chat_member` `{chatId, botUserId, fromUserId, oldStatus, newStatus, createdAt}` (статусы creator/administrator/member/left/kicked); internal API участников чата; Bot API getChatMember/getChatAdministrators/getChatMemberCount. Миграций нет.
- 2027-01-02 — #748 (эпик #689, волна B2): модерация ботом. Таблица `chat_bans` (V20270101_2); internal API `bans`/`pin`; события `bot.update.edited_message`, `edited_channel_post`, `chat_member` (`MessageUpdate.editedAt`, `ChatMemberUpdate.userId`). Вход забаненного по ссылке/приглашению/добавлению — 403. Клиентские контракты не менялись.
- 2026-12-31 — #690 (эпик #689, фаза 0): фундамент ботов. users.kind (USER/BOT/SYSTEM), таблицы bots/bot_commands, числовые id users.tg_num/chats.tg_num (последовательности), messages.chat_seq (+ chats.message_seq) и messages.reply_markup; UserResponse/ParticipantResponse/ContactInfo получают kind/isBot/isSystem, MessageResponse — replyMarkup/chatSeq; POST /api/chats/{c}/messages/{m}/callback, GET /api/chats/{c}/bot-commands, /api/features → bots; username на «bot» зарезервированы за ботами (регистрация — 400). Миграции V20261231_1…4.
- 2026-12-22 18:00:00 — backend 1.24.0 (#253): лента «Комментарии канала» — GET /api/chats/comment-threads, GET /api/chats/{chatId}/comments, POST /api/chats/{chatId}/comments/read (только OWNER/ADMIN); исправлена запись маркера прочтения комментариев (#83). Android 1.24.0: новый интерфейс для телефона и планшета, UI на Android View без Compose.
- 2026-12-21 21:00:00 — backend 1.23.0: стикеры принимают WebM (видеостикеры VP9/VP8, сигнатура EBML или video/webm) — конвертируются в анимированный WebP 512 px ≤ 6 с (#240).
- 2026-12-21 18:00:00 — backend 1.21.0: лимит длины body сообщения (#156, 4096 / 24576 для SECRET, при отправке и правке) и GIF для аватарок пользователя и чата (#173, image/gif хранится как есть).
- 2026-12-19 23:50:00 — #31 (B8): офлайн-кэш и очередь исходящих. POST /api/chats/{chatId}/messages принимает clientNonce — ключ идемпотентности для повторов из очереди клиента (новая таблица message_send_dedup, миграция V20261219_1, unique sender+chat+clientNonce; повтор возвращает уже созданное сообщение). Android: ChatRepository с cache-first чтением (чаты, лента, шапка, профили) и очередь исходящих outbox (сжатие/шифрование SECRET при постановке, flush или WorkManager); статусы очереди в Room, ретрай/удаление из пузыря; «Очистить кэш» outbox не трогает. Версии не менялись.

- 2026-12-14 18:52:52 — Создан проект «spiritus»: архитектура, компоненты и схема БД мессенджера.
- 2026-12-14 18:52:52 — Добавлены сессии и выход из аккаунта, пересылка, «Избранное», поиск/фильтры по сообщениям, медиа-виды вложений и админ-лимит загрузки, каналы с комментариями, папки чатов; версии затронутых компонентов подняты (DTO чата/сообщения/вложений и композит обмена сообщениями → v2).
- 2026-12-14 18:52:52 — Добавлен NGINX на периметре: весь внешний трафик через HTTPS 443 (HTTP 80 -> redirect), маршрутизация в spiritus-app и SSE-upstream; новый компонент comp_nginx_gateway v1, существующие версии не менялись.
- 2026-12-14 18:52:52 — Добавлены read-receipts по lastReadAt, сервис стикерпаков (PNG -> WebM синхронно, установка в профиль, снапшоты stickerpack:{id} переживают удаление пака), секретные E2EE-чаты с хранением на сервере 24 часа и опциональный ffmpeg медиа-воркер (приоритеты по нагрузке); версии DTO чата/сообщения/вложений и композита обмена сообщениями подняты до v3, новые компоненты — v1.

## Валидация спецификации

- **Статус:** валидно
- **Ошибки:** 0 · **Требует доработки:** 0
_Проблем не найдено._

## 8. Обязательные правила для LLM

Следующие правила носят **безусловный** характер. Их нарушение недопустимо:

1. **Строго по схемам.** Проектируй архитектуру ИСКЛЮЧИТЕЛЬНО по блок-схемам, связям и сущностям из этого документа. Схема — единственный источник истины.
2. **Никакой самостоятельности.** Не добавляй, не удаляй, не переименовывай, не объединяй и не переупорядочивай блоки, связи и сущности. Не выдумывай слои, сервисы и абстракции, которых нет на схеме.
3. **Стек — только из раздела «Стек».** Если язык/фреймворк указаны — используй их строго. Если отмечено «на усмотрение ИИ» — выбери подходящий вариант и кратко обоснуй выбор.
4. **Неоднозначность → пользователю.** Если схема неполна, допускает двоякое толкование или противоречит сама себе (нет связи, неясна граница ответственности, не указан тип данных и т.п.) — НЕ генерируй код и НЕ предлагай изменения молча: подсвети проблему пользователю и жди его решения.
5. **Ничего не обновляй до правки схемы.** Пока пользователь не поправит схему, не обновляй ни код, ни архитектуру, ни документацию — зафиксируй ожидание и остановись.
6. **Сомневаешься — спроси.** При любых пробелах задавай уточняющие вопросы вместо того, чтобы принимать решения за пользователя.

_Файл сгенерирован редактором llm-flow 2026-12-14 21:53._

### Приватность фото профиля (#332)

`avatarUrl` во всех ответах считается **для текущего зрителя**: своё фото видно всегда; режим «все» без исключений — основное фото;
иначе основное видят те, кто подходит под правило (при «все» — не в списке «скрыть», при «никто» — в списке «показать»;
список — пользователи и участники чатов), остальным — публичное фото или `null`. Ссылки на фото содержат id фото и не угадываются;
старая ссылка `/api/public/avatars/{userId}` (без зрителя) отдаёт основное фото, только если оно открыто всем без исключений, иначе публичное.

### Свои имена и фото контактов (#333)

Имя и фото, заданные мной для другого пользователя, сервер подставляет **только в ответы мне** — в профиль, участников чатов,
превью ответов, «Просмотры» и реакции; `realDisplayName` — настоящее имя (null, если не переименован). Своё фото контакта
важнее его фото и настроек приватности (#332); изменения самого пользователя на мои переименования не влияют.

### Удаление чужих сообщений (#274)

`DELETE /api/chats/{chatId}/messages/{messageId}`: своё сообщение удаляет автор; чужое — владелец или администратор
(`OWNER`/`ADMIN`) группы или канала, в том числе комментарии к постам. В личных чатах и обычным участникам — 403.
Править можно только свои сообщения.

### Опросы и списки задач (#327)

| Контроллер | Метод | Путь | Описание |
|---|---|---|---|
| MessageController | GET | /api/chats/{chatId}/messages/{messageId}/link-preview/image | (#19) картинка превью ссылки (png/jpeg/gif/webp, нужен токен участника); 404 — нет. Сама карточка — `MessageResponse.linkPreview {url, title, description, siteName, imageUrl}` (null — нет). Сервер строит превью асинхронно после коммита send/edit (первая http(s)-ссылка, OpenGraph; SSRF-защита: только публичные адреса, ≤3 редиректа, HTML ≤512 КБ, картинка ≤2 МБ, таймауты; SECRET — не строится) и после готовности шлёт `message.updated` — клиент перечитывает сообщение. Таблица `message_link_previews` (V20261224_6). |
| PollController | POST | /api/chats/{chatId}/polls | `{kind: POLL\|CHECKLIST, question ≤300, options[] (POLL 2..12, CHECKLIST 1..12, ≤100), multiple, anonymous, clientNonce}` → 201 MessageResponse; текст сообщения = вопрос; в SECRET — 400 |
| PollController | PUT | /api/chats/{chatId}/messages/{messageId}/poll/votes | `{optionIds}` — заменить мои голоса (пусто — отозвать); один ответ — ≤1; закрытый — 409 |
| PollController | POST | /api/chats/{chatId}/messages/{messageId}/poll/options/{optionId}/toggle | отметить/снять пункт списка (в канале — авторы постов) |
| PollController | POST | /api/chats/{chatId}/messages/{messageId}/poll/close | завершить — только автор |
| PollController | GET | /api/chats/{chatId}/messages/{messageId}/poll/voters | кто как голосовал — только открытые опросы (иначе 403) |

`MessageResponse.poll` — `{id, kind, question, multiple, anonymous, closed, voters, options: [{id, text, votes, chosen, doneBy, doneAt}]}`;
сводка грузится батчем на страницу ленты. Голос и отметка рассылают `message.updated`.

### Отложенные сообщения (#26, B13)

Таблица `scheduled_messages` (id, chat_id, author_id, body, reply_to_message_id, send_at, status PENDING/SENDING/SENT/CANCELLED/FAILED, message_id, error, created_at, updated_at).
Планировщик раз в 30 с (`spiritus.scheduled.check-ms`) отправляет созданные записи от имени автора через `MessageService.sendMessage` (clientNonce `sched:<id>`), публикуя обычные `message.created` / `chat-events`. Только текст и ответ; SECRET-чаты запрещены; срок — до 365 дней.

| Контроллер | Метод | Путь | Описание |
|---|---|---|---|
| ScheduledMessageController | POST | /api/chats/{chatId}/scheduled-messages | `{body 1..4096, sendAt (будущее, ≤365 дн.), replyToMessageId?, topicId? (тема форума, #682; не форум/чужая тема — 400; null — General)}` → 201 `ScheduledMessageResponse{id, chatId, body, replyToMessageId, topicId, sendAt, status, messageId, createdAt}`; не участник/подписчик канала — 403; SECRET, прошлое время — 400 |
| ScheduledMessageController | GET | /api/chats/{chatId}/scheduled-messages | мои PENDING в чате по `sendAt` |
| ScheduledMessageController | PATCH | /api/chats/{chatId}/scheduled-messages/{id} | `{body?, sendAt?}`; чужое — 404, не PENDING — 409 |
| ScheduledMessageController | DELETE | /api/chats/{chatId}/scheduled-messages/{id} | отмена → 204; чужое — 404, не PENDING — 409 |
### Прослушивание голосовых (#351)

`POST /api/attachments/{attachmentId}/listened` — отметить, что я прослушал голосовое (`VOICE`) или кружок (`VIDEO_MESSAGE`):
только участник чата сообщения, своё — без изменений, другие виды — 400; рассылает `message.updated`.
`AttachmentResponse.listenedByMe` — прослушано мной (на всех устройствах), `listened` — прослушано кем-то кроме отправителя
(null — не голосовое и не кружок); считается батчем на страницу.

### Свои смайлики (#319)

Пак стикеров получил вид `kind`: `STICKER` (по умолчанию) или `EMOJI` — свои смайлики (`POST /api/sticker-packs {title, description, isPublic, kind}`;
неизвестный вид — 400; `StickerPackResponse.kind`). Смайлики — обычные стикеры пака `EMOJI` (загрузка и отдача те же).
В тексте сообщения смайлик — токен `<:😀:packId:stickerId>`: клиент показывает картинку размером с эмодзи, а не умеющий —
запасной эмодзи из токена (его же — в превью, уведомлениях и цитатах).

### ICE-серверы для звонков (#464, эпик #425)

`GET /api/calls/ice-servers` (Bearer) → `{iceServers: [{urls[], username?, credential?}], ttlSeconds}`. Первый элемент — STUN
(`stun:IP:3478`), второй — TURN (`turn:…:3478?transport=udp|tcp`, `turns:…:5349?transport=tcp`) с временной учёткой coturn
(`use-auth-secret`): `username = "<unix-время-истечения>:<userId>"`, `credential = base64(HMAC-SHA1(TURN_SECRET, username))`,
срок `TURN_TTL_SECONDS` (3600). Без `TURN_SECRET`/`TURN_EXTERNAL_IP` → пустой `iceServers`. Порты coturn: 3478 UDP+TCP, 5349 TCP,
relay 49160–49200 UDP; relay в приватные сети и multicast запрещены.

### Звонки 1:1 (#465, эпик #425)

Только DIRECT-чат (иначе 400 `err_call_not_direct`; не участник — 404). Сервер хранит состояние (`calls`), ретранслирует SDP/ICE
(REST → RabbitMQ `spiritus.call-events`, ключ `call.#`, TTL 30 с → SSE) и пишет итог в чат; медиа идёт напрямую по WebRTC (ICE — #464).
- `POST /api/calls {chatId, video}` → 201 `CallResponse{id, chatId, peerUserId, direction IN|OUT, state RINGING|ACTIVE|ENDED, reason, video,
  createdAt, answeredAt, endedAt, durationSec, peer?}`. Если любой из двоих уже в RINGING/ACTIVE — сразу `ENDED/BUSY`.
- `POST /api/calls/{id}/accept` (получатель; второе устройство → 409 `err_call_answered_elsewhere`), `/decline` (получатель),
  `/hangup {reason?: "FAILED"}` (любой; RINGING → `CANCELLED`/`DECLINED`, ACTIVE → `COMPLETED`; повтор идемпотентен). Состояние закончилось — 409 `err_call_state`.
- `POST /api/calls/{id}/offer|answer {sdp}` (звонящий|получатель), `/ice {candidate, sdpMid, sdpMLineIndex}`, `/video` — 204; сигналинг только в ACTIVE.
- `GET /api/calls?cursor&limit` (история, новые сверху, `nextCursor`), `GET /api/calls/active` (200 или 204 — догон после рестарта/потери SSE), `GET /api/calls/{id}`.
- RINGING старше 45 с → `ENDED/MISSED` (фоновая задача, `spiritus.calls.timeout-check-ms`); ACTIVE старше 4 ч → `FAILED`.
- Приватность: `GET/PUT /api/users/me/privacy/calls {mode: EVERYONE|CONTACTS|NOBODY}`, `NULL` = CONTACTS (звонящий должен быть в контактах получателя,
  `user_contacts`); отказ (и блокировка — порт `UserBlockPolicy`, пока заглушка) — 403 `err_call_privacy`, звонок не создаётся. Колонка `users.calls_privacy`.
- «Что нового» от @spiritus (#697): `POST /api/users/me/app-version {platform: android|web, version: ^\d+(\.\d+){0,3}$}` → 204 (400 при неверных);
  `GET/PATCH /api/users/me/notification-settings {releaseNotesOptOut}`; колонка `users.release_notes_optout`, таблица `release_note_deliveries(user_id, platform, version)`.
  `GET /api/users/me/release-notes?from=<установленная>&to=<новая>` → `{text}` (склейка версий (from,to], от новой к старой; `text=null` — заметок нет; 400 при неверных версиях) — для диалога обновления Android (#733).
  Заметки — `spiritus-app/src/main/resources/release-notes/<версия>.md`; сообщение «Что нового в X» склеивает версии (последняя доставленная, текущая], от новой к старой;
  без истории — только текущая; web: текущая = новейшая версия каталога. Кнопка `rn:optout` → отписка, тост «Больше не пришлю».
- SSE (имя события = `type`; поля `callId, chatId, actorId, fromUserId, state, reason, video, acceptedSessionId, kind, sdp, candidate, sdpMid, sdpMLineIndex, at`):
  `call.incoming` → получатель, все устройства; `call.accepted` → оба, все устройства (`acceptedSessionId` — остальные устройства получателя гасят звонок);
  `call.ended` → оба; `call.signal` (`kind` OFFER|ANSWER|ICE) → только сессия собеседника.
- Бабл итога: сообщение от звонящего, `MessageResponse.call = {callId, state, reason, video, durationSec}`, `body` — запасной текст
  («📞 Звонок · 12:34», «📹 Видеозвонок · 12:34», «📞 Пропущенный звонок», «📞 Звонок отклонён», «📞 Звонок отменён», «📞 Звонок не удался»); правка — 409.
- `PUT /api/users/{id}/contact` безопасен при параллельных запросах (оба 204).

**Карточка-приглашение (#572).** `MessageResponse.invite = {chatId, chatType: GROUP|CHANNEL, title, avatarUrl, role, status: PENDING|ACCEPTED|DECLINED|EXPIRED, expiresAt, inviteeId}` (null — не приглашение или устаревший бабл). EXPIRED вычисляется: PENDING и `now > expiresAt`; REJECTED отдаётся как DECLINED. Кнопки «Вступить/Подписаться» и «Отклонить» клиент показывает только `inviteeId == я` при PENDING. Таблица `chat_invites` (V20261225_3): `message_id` (FK messages, ON DELETE SET NULL), `expires_at`. Пересланная копия — обычный текст без `invite`.

### Расшифровка голосовых (#371)

Включается переменной `TRANSCRIBE_API_URL` — адрес OpenAI-совместимого сервиса распознавания (Whisper, faster-whisper-server,
LocalAI, OpenAI): сервер шлёт `POST {url}/audio/transcriptions` (multipart `file`, `model` = `TRANSCRIBE_MODEL`, опционально
`language` = `TRANSCRIBE_LANGUAGE`, `Authorization: Bearer TRANSCRIBE_API_KEY`). `GET /api/features` (без токена) → `{transcription, bots}` (`bots: true` — сервер знает ботов, #690).
`POST /api/attachments/{id}/transcription` — поставить голосовое/кружок в очередь (один поток; участник чата; SECRET — 400;
готовое не пересчитывается, после сбоя — повтор) → `{status: PENDING|DONE|FAILED, text}`. Результат — в
`AttachmentResponse.transcription` (одна расшифровка на вложение, общая для участников), готовность — `message.updated`.

### Темы (форум) в группах (#424, часть A — бэкенд)

Группа (`GROUP`) может работать как форум: `chats.is_forum`, таблицы `chat_topics(id, chat_id, title, icon_color, icon_emoji, created_by, created_at, closed_at, is_general, last_message_at)` и
`chat_topic_reads(topic_id, user_id, last_read_at)`, колонка `messages.topic_id` (миграция `V20261225_2__forum_topics.sql`). Права: форум включают OWNER/ADMIN; темы создаёт любой участник;
правят/закрывают/удаляют автор темы и OWNER/ADMIN; «General» (одна на чат, `general=true`) не удаляется и не правится; в неё попадают сообщения без темы и все старые. Совместимость: старые клиенты
не передают `topicId` — видят всю ленту группы, отправка уходит в General. `MessageResponse.topicId` и `ChatResponse.forum` — аддитивные поля. Реалтайм: событие `chat.topics`
(`ChatEvent.CHAT_TOPICS`, chatId, actorId) на create/update/delete/включение-выключение форума; `message.created` как прежде (клиент читает `topicId` из сообщения).
