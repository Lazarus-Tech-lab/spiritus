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
| `sendMessage` | `chat_id` (= `chats.tg_num`), `text`, `parse_mode` (HTML / MarkdownV2 / Markdown) или `entities` (переводятся в разметку Spiritus; разбор не удался — текст уходит как есть, без ошибки), `reply_markup` (`inline_keyboard` / `keyboard` / `remove_keyboard` / `force_reply`, иначе 400; до 8 КБ), `reply_to_message_id` или `reply_parameters.message_id`. Ответ — `Message{message_id=chat_seq, from=бот, chat{id,type}, date, text (без разметки), entities, reply_markup (inline)}`. Нет чата или чат SECRET — 400 `Bad Request: chat not found`; бот не участник или не может писать (канал) — 403 `Forbidden: …`; в личку, где человек ещё ничего не писал, — 403 `Forbidden: bot can't initiate conversation with a user`; заблокировавшему бота — 403 `Forbidden: bot was blocked by the user`; пустой текст — 400. Медиа — позже. Отправка идёт через внутренний API app, события и push — как у обычного сообщения |
| `setWebhook` | `url` (http/https, любой адрес, в т.ч. внутренний; пустой — удаление), `certificate` (multipart-файл или PEM-строка), `secret_token` (1-256, `[A-Za-z0-9_-]`, иначе 400), `allowed_updates`, `max_connections` (1..100, по умолчанию 40; хранится и отдаётся, параллельная доставка не реализована), `drop_pending_updates`. Подробности - раздел «Webhook» |
| `deleteWebhook` | очищает настройки webhook; `drop_pending_updates=true` ещё и удаляет очередь `bot_updates` |
| `getWebhookInfo` | `url`, `has_custom_certificate`, `pending_update_count` (число записей в `bot_updates`), `max_connections`, `allowed_updates`, `last_error_date`/`last_error_message` (только если была ошибка доставки) |
| `editMessageText` | `chat_id`, `message_id` (= chat_seq), `text`, `parse_mode`/`entities`, `reply_markup` (без него кнопки снимаются, как в Telegram). Ответ — `Message` с `edit_date`. Чужое сообщение — 400 `message can't be edited`, без изменений — 400 `message is not modified`, неизвестный id — 400 `message to edit not found`. `inline_message_id` не поддерживается |
| `editMessageReplyMarkup` | то же, меняются только кнопки (`reply_markup` не задан — кнопки сняты) |
| `deleteMessage` | `chat_id`, `message_id` -> `true`. Своё — всегда, чужое — только если бот админ группы или канала, иначе 400 `message can't be deleted`; неизвестный id — 400 `message to delete not found` |
| `sendChatAction` | любое `action` -> «печатает…» (`chat.typing`), `true` |
| `setMyCommands` / `getMyCommands` / `deleteMyCommands` | `commands` (до 100, `command` = `[a-z0-9_]{1,32}`, описание 1..256, иначе 400), `scope` (`default`, `all_*` -> для всех чатов; `chat`, `chat_administrators`, `chat_member` -> только этот чат), `language_code`. Команды видны в «/» приложения |
| `getChat` | `chat_id` -> `Chat{id, type, title или first_name/username}`; бот не участник или чат SECRET — 400 `chat not found` |
| безвредные, всегда `{"ok":true,"result":true}` | `logOut`, `close`, `setMyName`, `setMyDescription`, `setMyShortDescription`, `setChatMenuButton`, `setMyDefaultAdministratorRights` |

Остальное (файлы и др.) — `404`; появится в следующих задачах эпика.

### Лимиты (#714)
`sendMessage`, `editMessageText`/`editMessageReplyMarkup`, `deleteMessage`, `sendChatAction`, команды, `answerCallbackQuery`, `answerInlineQuery`: ~30 запросов в секунду на бота; `sendMessage` дополнительно 1 в секунду на личный чат и 20 в минуту на группу или канал. Превышение — `429 {"ok":false,"error_code":429,"description":"Too Many Requests: retry after N","parameters":{"retry_after":N}}`, N — целое, >= 1. Окна скользящие, в памяти одного инстанса bot-api. `getUpdates` и `getMe` не ограничиваются. Попытка засчитывается до обращения к Spiritus: неудачный `sendMessage` (403/400/500) тоже тратит лимит.

### getUpdates
- Обновления лежат в `bot_updates` (PK `bot_user_id, update_id`); `update_id` = `++bots.last_update_id` (атомарно, строка бота блокируется на время `UPDATE`).
- `offset > 0` подтверждает и удаляет обновления с `update_id < offset`; без `offset` обновления отдаются повторно. Отрицательный `offset` игнорируется.
- `timeout > 0` и пустая очередь: запрос ждёт (DeferredResult) до `timeout` с, будится вставкой нового обновления; по истечении — `result: []`.
- `allowed_updates`: список типов фильтрует выдачу и запоминается в `bots.allowed_updates`; пустой список сбрасывает фильтр. Без параметра действует запомненный.
- Хранение: `CleanupJob` удаляет обновления старше 24 ч.

### Webhook
- Настройки лежат в `bots.webhook_*` (миграция `V20261231_9`). Пока webhook задан, `getUpdates` отвечает `409 Conflict: can't use getUpdates method while webhook is active; use deleteWebhook to delete the webhook first`.
- Доставка: `POST` JSON `Update`, заголовок `X-Telegram-Bot-Api-Secret-Token` (если задан `secret_token`), таймаут 10 с, редиректы не выполняются (3xx = ошибка). 2xx - запись удаляется из `bot_updates`; иначе в `last_error_*` пишется ошибка и доставка повторяется с паузой 1 с, x2, максимум 60 с. Порядок `update_id` сохраняется: доставка последовательная по боту (`max_connections` на неё не влияет). Обновления, не входящие в `allowed_updates` webhook-а, отбрасываются.
- Адрес может быть любым (внутренняя сеть, localhost, IP), схемы `http` и `https`.
- TLS: если задан `certificate` - сервер бота должен предъявить именно этот сертификат (пиннинг листа цепочки, имя хоста и системные CA не проверяются); без него - обычная проверка по системным CA и имени хоста. Секрет и сертификат не логируются, сообщение об ошибке обрезается до 256 символов.
- Отозванный токен прекращает доставку. Запись в очереди живёт не дольше 24 ч (`CleanupJob`) и для webhook.
- Ограничения: битый payload или постоянный не-2xx стопорит очередь бота (порядок важнее) до очистки `CleanupJob` через 24 ч; при переключении webhook и `getUpdates` возможны гонки и дубль обновления; бэкофф хранится в памяти инстанса и сбрасывается при рестарте. `setWebhook` без `allowed_updates` сохраняет прежний список; `certificate` больше 1 МБ или не PEM X.509 - 400.
- Подхват после рестарта и по истечении паузы - периодический обход (`spiritus.bot-api.webhook.sweep-interval-ms`, 5 с); захват бота между инстансами - `bots.webhook_locked_until`.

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
- `sendMessage` только с текстом (без разметки, ответов, markup), нет файлов — позже.
- Параллельные `getUpdates` одного бота не конфликтуют (нет 409).
- Идентификаторы колбэков и inline-запросов — UUID-строки.
- `message` приходит только для текстовых сообщений (и подписи медиа) в личке с ботом; стикеры, пересылки и контакты боту пока не уходят. Сообщения в группах — позже.
