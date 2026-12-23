---
paths:
  - "spiritus-app/**"
  - "spiritus-notification/**"
  - "spiritus-media/**"
  - "scripts/pgcheck/**"
---

# Бэкенд (Spring Boot, `ru.spiritus`) — правила, грабли

## Архитектура (гексагональная)
- `domain/` — чистые классы без Spring/JPA. Инварианты — здесь.
- `application/port/out/` — интерфейсы репозиториев и внешних систем; `application/service/` — use-case'ы (`ChatService`, `MessageService`, `AuthService`, `AttachmentService`, `StickerPackService`, `UserService`).
- `infrastructure/` — JPA-адаптеры (`persistence/adapter`, `persistence/entity`), security (JWT-фильтр), Redis presence, RabbitMQ, `LocalFileStorage`, ffmpeg.
- `web/` — контроллеры, DTO (`web/dto/*WebDtos.java`), `ApiMapper`, обработчик ошибок.
- Ошибки — через `ApiException.validation/notFound/forbidden/conflict/...` → единый `ErrorResponse`.
- Миграции: `spiritus-app/src/main/resources/db/migration/V{N}__*.sql`. Только **новые** файлы, существующие не править. `notification`/`media` используют ту же БД без Flyway (`ddl-auto: validate`) — при изменении таблиц, которые они читают, обновить их JPA-entity.

## Грабли
- `notifications.is_read` выставляет `MessageService.markRead` (native UPDATE в app). App-сторона маппит все колонки `notifications`, т.к. тесты на H2 строят схему через `create-drop`, а не Flyway — **новые колонки таблиц нужно маппить в обоих модулях**, иначе native-запросы упадут в тестах.
- Реалтайм: `message.created` → уведомления (`notifications`), а правки/удаления/прочтения/«печатает…» — лёгкие `ChatEvent` через очередь `chat-events` без записи в БД. Декларация очереди `chat-events` должна совпадать в app и notification (иначе RabbitMQ отвергнет `PRECONDITION_FAILED`). `chat.updated`/`user.updated` (ключ `user.#` — вторая привязка той же очереди); `message.created` — только автору для его других устройств; `ParticipantResponse.updatedAt` сбрасывает кэш аватарки.
- Тесты бэка на H2 без Flyway: SQL миграций (Postgres-специфичный) тестами не проверяется. Его проверяет `scripts/pgcheck` — все миграции во встроенном PostgreSQL 16 (без Docker; шаг CI): `mvn -q -f scripts/pgcheck/pom.xml compile exec:java -Dexec.args="$PWD/spiritus-app/src/main/resources/db/migration"`.
- Интеграционный тест стикеров (`V4FlowIntegrationTest.stickerPackFlow`) вызывает **настоящий ffmpeg**: без него в PATH падает с «invalid PNG image».
- N+1 в `ChatService.listMyChats` и `ApiMapper.toMessageResponse` устранён (#12, #204) — батч-запросы на страницу и батч-маппинг ленты; не возвращать поштучные запросы.
- Перед изменением API — сверяться с `spiritus.md`; при смене контракта обновить DTO на бэке, `data/Dto.kt` на Android, `spiritus-web/src/lib/api.js`, Postman-коллекцию и при необходимости `spiritus.md`.
- Новое событие реалтайма = публикация в RabbitMQ из `spiritus-app` (после коммита, как `RabbitMessageEventPublisher`) + обработка в `spiritus-notification` + разбор в `SseClient`/`SseHub` на Android.
- Бэкенд-версия поднимается в `pom.xml` (родитель + `<parent>` в трёх модулях; новая миграция/поведение — minor, фикс — patch). Dockerfile'ы версию не содержат.
