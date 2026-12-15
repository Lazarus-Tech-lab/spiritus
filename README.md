# spiritus

Базовый мессенджер: личные чаты 1-на-1 и беседы, сообщения и вложения, отдельный сервис уведомлений на RabbitMQ и доставка через SSE. Java 21 / Spring Boot 3.4.1, Maven, PostgreSQL + Flyway, Redis (presence/кэш), RabbitMQ.

Реализация строго по `spiritus.md` (схема — единственный источник истины), с принятыми владельцем решениями по неоднозначностям схемы:

- **Два процесса:** `spiritus-app` (:8080) и `spiritus-notification` (:8081, отдельный процесс: NotificationWorker + NotificationService + EventStreamService). SSE-эндпоинт фактически предоставляется notification-приложением; основное приложение только публикует `message.created` в RabbitMQ после коммита TX.
- **SSE-авторизация:** `Authorization: Bearer` или `?access_token=` (браузерный EventSource), иначе 401.
- **Дефолты:** access JWT 15 мин, refresh 7 дней (SHA-256 hash в БД, httpOnly cookie `refreshToken`, ротация + reuse-revoke-all); presence TTL 90 с (продлевается SSE heartbeat каждые ~30 с; при отключении SSE ключ удаляется и в БД пишется lastSeenAt); файл ≤ 10 МБ (image/*, text/*, pdf, zip); курсор чатов — opaque base64 по `updatedAt|id`, limit 1..100 (default 50); история — `before`/`after` ISO-момент + limit; аватарка задаётся отдельным POST /api/users/me/avatar (JPEG/PNG/WebP ≤10 МБ, публичная отдача /api/public/avatars/{userId}); UNIQUE `users.username` и `notifications(message_id, recipient_id)`; DIRECT: создатель = OWNER; сообщение только с непустым body.
- Logout-эндпоинта в схеме нет — не добавлен.
- Поиск по нику: параметр `q` (дополнительно принимаются `nickname`/`query`/`prefix`); пустой запрос — 400.
- Профиль: `statusText` до 255 символов чистого текста (HTML/управляющие символы — 400, пустая строка очищает), аватарка JPEG/PNG/WebP до 10 МБ по ключу `avatars/{uuid}.{ext}` с публичной отдачей `/api/public/avatars/{userId}`; `UserResponse` обогащён `avatarUrl/statusText/online/lastSeenAt`, участники чатов — также.

## v3 (сессии, каналы, «Избранное», папки, админ-лимит)

- Сессии устройств: `UserSession` вместо refresh_tokens; access JWT содержит `sid`/`role`. Эндпоинты logout/logout-all/sessions; access после logout доживает до TTL (stateless), refresh — нет.
- SELF-диалог «Избранное» создаётся при регистрации; CHANNEL с ролями OWNER/ADMIN/POSTER/SUBSCRIBER, allowComments, комментарии к постам (parentMessageId + commentCount), пересылка с снапшотом ника, поиск по чату и фильтры MEDIA/LINKS/DOCUMENTS.
- Вложения по видам: kind IMAGE/AUDIO/VIDEO/VOICE/VIDEO_MESSAGE/DOCUMENT, durationSec обязателен для VOICE/VIDEO_MESSAGE (<=180).
- Серверные папки чатов (макс. 10 на пользователя, назначение `PATCH /api/chats/{id}/folder`).
- Админ-лимит загрузки: `GET/PUT /api/admin/settings` (только ADMIN, 1–100 МБ, по умолчанию 10; применяется к вложениям и аватаркам). Первый админ — через env `SPIRITUS_ADMIN_USERNAMES` (comma-separated username, применяется при register/login).
- NGINX на периметре: `nginx` сервис (:80 -> redirect на :443 TLS, маршруты /api/** в app, /api/events/stream в notification с proxy_buffering off, limit_req на /api/auth/*, client_max_body_size 100m). Порты бэкенда наружу не публикуются. Сертификат в `nginx/certs/` — самоподписанный dev.

## v4 (read-receipts, стикерпаки, SECRET-чаты, медиа-воркер)

- Read-receipts по `lastReadAt`: история обогащена `readByMe/readCount/isReadByAll`, `GET .../messages/{id}/read-receipts` виден отправителю; `lastReadAt` также отдаётся в участниках чата.
- Стикерпаки: создание/каталог/установка в профиль, PNG синхронно конвертируется ffmpeg в WebM VP9 512x512 (лимит пака 120; soft-delete, отправленные снапшоты переживают удаление пака). Отправка стикера — `stickerId` в сообщении.
- SECRET E2EE-чаты на двоих: сервер хранит только шифротекст + nonce с TTL 24 часа (cleanup по расписанию раз в минуту удаляет строки и файлы), поиск/LINKS/пересылка/стикеры запрещены, превью в списке чатов без текста.
- Опциональный `spiritus-media` воркер (ffmpeg, `MEDIA_WORKER_ENABLED=true` в .env/compose): очередь `media-processing` с приоритетами (IMAGE high, AUDIO normal при CPU <70%, VIDEO low с задержкой 30 мин), processed-вариант отдаётся через content после DONE; по умолчанию выключен — задачи копятся, всё остаётся в оригиналах.

## Запуск

```bash
docker compose up --build
```

- API: http://localhost:8080 (Swagger: /swagger-ui.html)
- SSE: http://localhost:8081/api/events/stream
- RabbitMQ management: http://localhost:15672

Локально без Docker нужны PostgreSQL/Redis/RabbitMQ на localhost (переменные окружения — см. `application.yml` обоих модулей), затем:

```bash
mvn -pl spiritus-app spring-boot:run
mvn -pl spiritus-notification spring-boot:run
```

## Продакшен и автообновление

Сервер на готовых образах из GHCR с автообновлением из `master`, публикация APK и самообновление приложения — см. [docs/DEPLOY.md](docs/DEPLOY.md). Перед `docker compose up` задайте `JWT_SECRET` в `.env` (см. `.env.example`).

## Тесты

```bash
mvn test
```

JUnit 5: unit-тесты домена и сервисов, интеграционные MockMvc-тесты на H2 (полный сценарий мессенджера + fallback SSE-авторизации) и контрактные проверки форм DTO. Для запуска с реальными PostgreSQL/RabbitMQ поднимите `docker compose up postgres rabbitmq redis` и уберите профиль `test`.

## Структура

- `spiritus-app/src/main/resources/db/migration/V1__init.sql` — схема БД по таблице спецификации (7 таблиц).
- Пакеты `ru.spiritus`: `domain` (без Spring/JPA) → `application/port/out` + `application/service` → `infrastructure` (JPA-адаптеры, security, Redis, RabbitMQ, FileStorage) → `web` (контроллеры/DTO/ошибки).
- `spiritus-notification` — пакет `ru.spiritus.notification`, та же схема БД без Flyway (миграции применяет основное приложение).
- `postman/spiritus.postman_collection.json` — коллекция по всем эндпоинтам схемы.
