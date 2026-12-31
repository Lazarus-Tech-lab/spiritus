# Bot API Spiritus (`spiritus-bot-api`)

Telegram-совместимый HTTP API для ботов (#695). Сервис — отдельный модуль `spiritus-bot-api` (порт 8083, общая БД и RabbitMQ, миграции ведёт `spiritus-app`). Снаружи — через nginx: `https://<хост>:<порт>/bot<token>/<method>`.

Токен выдаёт @botfather (`<tg_num>:<35 символов>`). Сервер использует самоподписанный сертификат: клиент закрепляет его (`/api/server-cert.pem`), как и приложение.

## Транспорт
- `GET` и `POST` на `/bot<token>/<method>`; параметры — в query, `application/x-www-form-urlencoded`, `multipart/form-data` или `application/json`. Структурные поля в form/multipart (`allowed_updates`, `results`) — JSON-строкой.
- Имя метода регистронезависимо.
- Успех: `200 {"ok":true,"result":...}`. Ошибка: HTTP-статус = `error_code`, тело `{"ok":false,"error_code":N,"description":"...","parameters"?}`.
- Неверный или отозванный токен: `401 Unauthorized` (проверка идёт раньше поиска метода). Хеш токена — SHA-256 hex, как в `BotTokenService`.
- Неизвестный метод: `404 Not Found: method not supported by Spiritus`.
- `/file/bot<token>/...`: маршрутизируется в сервис, пока всегда `404` (getFile — отдельная задача).
- nginx отдаёт сервису только `^/(file/)?bot\d+:`; ссылки веба `/bot/<username>` не затрагиваются.

## Методы
| Метод | Поведение |
|---|---|
| `getMe` | `User{id=users.tg_num, is_bot:true, first_name, username, can_join_groups, can_read_all_group_messages (= !privacy_mode), supports_inline_queries}` |
| `getUpdates` | `offset`, `limit` (1..100, по умолчанию 100), `timeout` (0..50), `allowed_updates` |
| `answerCallbackQuery` | `callback_query_id` (UUID из `callback_query.id`), `text`, `show_alert`, `url` -> очередь `bot-callback-answers`; `cache_time` игнорируется |
| `answerInlineQuery` | `inline_query_id`, `results` (массив), `cache_time`, `is_personal`, `next_offset`, `switch_pm_text`+`switch_pm_parameter` или `button{text,start_parameter}` -> очередь `bot-inline-answers` |
| `getWebhookInfo` | `{url:"",has_custom_certificate:false,pending_update_count:0}` (вебхуков пока нет) |
| безвредные, всегда `{"ok":true,"result":true}` | `logOut`, `close`, `deleteWebhook`, `setMyCommands`, `deleteMyCommands`, `setMyName`, `setMyDescription`, `setMyShortDescription`, `setChatMenuButton`, `setMyDefaultAdministratorRights`, `sendChatAction` |

Остальное (`sendMessage` и др., `setWebhook`, файлы) — `404`; появится в следующих задачах эпика.

### getUpdates
- Обновления лежат в `bot_updates` (PK `bot_user_id, update_id`); `update_id` = `++bots.last_update_id` (атомарно, строка бота блокируется на время `UPDATE`).
- `offset > 0` подтверждает и удаляет обновления с `update_id < offset`; без `offset` обновления отдаются повторно. Отрицательный `offset` игнорируется.
- `timeout > 0` и пустая очередь: запрос ждёт (DeferredResult) до `timeout` с, будится вставкой нового обновления; по истечении — `result: []`.
- `allowed_updates`: список типов фильтрует выдачу и запоминается в `bots.allowed_updates`; пустой список сбрасывает фильтр. Без параметра действует запомненный.
- Хранение: `CleanupJob` удаляет обновления старше 24 ч.

## Обновления
Источник — очередь `bot-updates` (ключ `bot.update.<тип>`, обменник `spiritus.events`).

| Тип | Telegram-объект | Примечания |
|---|---|---|
| `message` | `Update.message` | только личка с ботом; `message_id` = `messages.chat_seq`, `chat.id` = `chats.tg_num`, `chat.type` = `private`; `/команда` -> entity `bot_command`; `reply_markup`, `reply_to_message` (минимальный) |
| `callback_query` | `Update.callback_query` | `id` = UUID колбэка (его же ждёт `answerCallbackQuery`), `message` — сообщение с кнопками, `chat_instance` = `chats.tg_num` |
| `inline_query` | `Update.inline_query` | `id` = UUID запроса, `chat_type` по типу чата |
| `chosen_inline_result` | `Update.chosen_inline_result` | `result_id`, `from`, `query` (`inline_message_id` нет) |

Пользователь: `id` = `users.tg_num`, `first_name` = `display_name`, `username`, `is_bot`.

## Формат inline-результатов
`answerInlineQuery.results` переводятся во внутренний формат app: `article` — `input_message_content.message_text` -> `message.text`, `reply_markup` -> `message.replyMarkup`; для остальных типов snake_case-поля превращаются в camelCase (`attachment_id` -> `attachmentId`, `sticker_id` -> `stickerId`, `thumb_attachment_id`). Внешних URL файлов нет: только вложения самого бота.

## Известные отличия от Telegram
- Нет вебхуков, лимитов (429), `sendMessage`, файлов — позже.
- Параллельные `getUpdates` одного бота не конфликтуют (нет 409).
- Идентификаторы колбэков и inline-запросов — UUID-строки.
- `message` приходит только для текстовых сообщений (и подписи медиа) в личке с ботом; стикеры, пересылки и контакты боту пока не уходят. Сообщения в группах — позже.
