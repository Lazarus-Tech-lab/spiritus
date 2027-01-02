# Bot API Spiritus (`spiritus-bot-api`)

Telegram-совместимый HTTP API для ботов (#695). Сервис — отдельный модуль `spiritus-bot-api` (порт 8083, общая БД и RabbitMQ, миграции ведёт `spiritus-app`). Снаружи — через nginx: `https://<хост>:<порт>/bot<token>/<method>`.

Токен выдаёт @botfather (`<tg_num>:<35 символов>`). Сервер использует самоподписанный сертификат: клиент закрепляет его (`/api/server-cert.pem`), как и приложение.

## Подключение библиотек (#736)
Готовые библиотеки для Telegram работают со Spiritus без правок кода бота: меняются только адрес сервера и доверенный сертификат.

1. Создайте бота у @botfather (`/newbot`), сохраните токен. Для inline-режима — `/setinline` и подсказка для поля ввода («-» — выключить).
2. Скачайте сертификат сервера: `curl -k -o cert.pem https://<хост>:<порт>/api/server-cert.pem` и сверьте отпечаток (`openssl x509 -in cert.pem -noout -fingerprint -sha256`) с отпечатком, который знает администратор сервера (ссылку на сертификат даёт и @botfather вместе с токеном). Сертификат самоподписанный — бот должен доверять **только** ему, отключать проверку TLS не нужно.
3. Укажите адрес `https://<хост>:<порт>` вместо `https://api.telegram.org` — файлы библиотеки сами берут с `/file/bot<token>/…`.

Ниже `URL = "https://<хост>:<порт>"`, `CA = "cert.pem"`. Проверенные версии — `bot-compat/python/requirements.txt` и `bot-compat/node/package.json`.

**python-telegram-bot** (v21.6+)
```python
import ssl
from telegram.ext import Application
from telegram.request import HTTPXRequest

ctx = ssl.create_default_context(cafile=CA)
app = (Application.builder().token(TOKEN)
       .base_url(f"{URL}/bot").base_file_url(f"{URL}/file/bot")
       .request(HTTPXRequest(httpx_kwargs={"verify": ctx}))
       .get_updates_request(HTTPXRequest(httpx_kwargs={"verify": ctx}, read_timeout=60))
       .build())
```

**aiogram 3**
```python
import ssl
from aiogram import Bot
from aiogram.client.session.aiohttp import AiohttpSession
from aiogram.client.telegram import TelegramAPIServer

session = AiohttpSession(api=TelegramAPIServer.from_base(URL))
session._connector_init["ssl"] = ssl.create_default_context(cafile=CA)  # публичного параметра для CA у aiogram нет
bot = Bot(TOKEN, session=session)
```

**Telegraf 4**
```js
const https = require('https');
const agent = new https.Agent({ ca: require('fs').readFileSync(CA) });
const bot = new Telegraf(TOKEN, { telegram: { apiRoot: URL, agent } });
// файл: (await ctx.telegram.getFileLink(file_id)).href — качать с тем же agent
```

**grammY**
```js
const bot = new Bot(TOKEN, { client: { apiRoot: URL, baseFetchConfig: { agent } } }); // agent — как у Telegraf
// файл: `${URL}/file/bot${TOKEN}/${(await ctx.getFile()).file_path}`
```
Для Node-ботов вместо `agent` можно задать переменную окружения `NODE_EXTRA_CA_CERTS=cert.pem`.

### Один процесс — Telegram и Spiritus
aiogram поллит несколько ботов одним диспетчером; ответ уходит тому серверу, откуда пришло обновление (aiogram привязывает бота к объектам апдейта):
```python
tg_bot = Bot(TG_TOKEN)                           # api.telegram.org
sp_bot = Bot(SP_TOKEN, session=session)          # сессия Spiritus из примера выше
dp = Dispatcher()

@dp.message(F.text)
async def echo(m: Message):
    await m.answer(m.text)                       # в Telegram или в Spiritus — откуда пришло

await dp.start_polling(tg_bot, sp_bot)
```
В python-telegram-bot и Telegraf то же — два экземпляра `Application`/`Telegraf` в одном процессе (`asyncio.gather` / два `launch()`).

### Кросспостер каналов
Бот — админ Telegram-канала и канала Spiritus; посты из Telegram повторяются в Spiritus:
```python
@dp.channel_post(F.text)
async def repost(post: Message):
    if post.bot is tg_bot:
        await sp_bot.send_message(SP_CHANNEL_ID, post.html_text, parse_mode="HTML")
```
`SP_CHANNEL_ID` (`chats.tg_num`) бот узнаёт сам: когда владелец добавляет его в канал Spiritus (участник канала, роль «Администратор» для публикации), боту приходит `my_chat_member` с `chat.id` (#698, закрывает #743). Обратное направление — Spiritus → Telegram — тоже работает: посты канала Spiritus приходят боту-участнику как `channel_post`:
```python
@dp.my_chat_member()
async def joined(ev: ChatMemberUpdated):
    print("канал Spiritus:", ev.chat.id, ev.new_chat_member.status)   # сохранить как SP_CHANNEL_ID

@dp.channel_post(F.text)
async def to_telegram(post: Message):
    if post.bot is sp_bot:
        await tg_bot.send_message(TG_CHANNEL_ID, post.html_text, parse_mode="HTML")
```
Публиковать в канал Spiritus может только бот с ролью «Администратор» (подписчику — 403 `Forbidden`).

### Проверка совместимости
`bash scripts/harness/bot-compat.sh [ptb aiogram telegraf grammy]` поднимает тестовый стек (`bot-compat/docker-compose.yml`: postgres, redis, rabbitmq, app, bot-api, nginx с самоподписанным TLS), создаёт ботов через @botfather и прогоняет на каждой библиотеке сценарии: `setMyCommands`, эхо с `parse_mode=HTML` и `reply_parameters`, кнопки + `answerCallbackQuery` + `editMessageText`, inline (`answerInlineQuery` и отправка результата), файл туда-обратно (`getFile` + скачивание + `sendDocument`, сверка SHA-256), правка и удаление. Проверяются полученные сообщения и ответы, любая ошибка внутри бота — провал. В CI — workflow `bot-compat` на PR, затрагивающих ботов (не обязательная проверка).

## Сводка поддержки
| Область | Методы | Статус |
|---|---|---|
| Бот | `getMe`, `logOut`, `close` | поддержано (`logOut`/`close` — см. отличия) |
| Обновления | `getUpdates`, `setWebhook`, `deleteWebhook`, `getWebhookInfo` | поддержано; `max_connections` не распараллеливает доставку |
| Сообщения | `sendMessage`, `editMessageText`, `editMessageReplyMarkup`, `deleteMessage`, `forwardMessage`, `copyMessage`, `sendChatAction` | поддержано; `inline_message_id` — нет; `sendChatAction` — всегда «печатает» |
| Файлы | `sendPhoto`, `sendDocument`, `sendVoice`, `sendVideo`, `sendAudio`, `sendSticker`, `getFile` | поддержано; `width`/`height` = 0, без `thumbnail`/`has_spoiler` |
| Кнопки | `answerCallbackQuery`, `reply_markup` всех четырёх видов | поддержано; `cache_time` игнорируется |
| Inline | `answerInlineQuery` | частично: `article`, `photo`, файлы самого бота; gif/sticker/document — #740 |
| Команды и профиль | `setMyCommands`/`getMyCommands`/`deleteMyCommands`, `setMyName`, `setMyDescription`, `setMyShortDescription` и `get*` | поддержано; `language_code` — только у команд |
| Чаты | `getChat`, `getChatMember`, `getChatAdministrators`, `getChatMemberCount` (#698) | `getChat` — id, тип, название/имя; статусы `creator`/`administrator`/`member`/`restricted` (#752)/`left`; у `restricted` — `is_member`, `can_send_*`, `until_date`; приглашения — нет |
| Модерация | `banChatMember`, `unbanChatMember`, `pinChatMessage`, `unpinChatMessage`, `unpinAllChatMessages` (#748) | Бот — администратор группы/канала (владелец/админ), иначе 400 `not enough rights to manage the chat`; владелец чата — 400 `can't remove chat owner`; личный чат для ban/unban — 400. `banChatMember`: участник удаляется, вход по ссылке, принятие приглашения и добавление владельцем → 403 «user is banned in this chat» до `until_date` (`0`, нет, раньше чем через 30 с или позже чем через 366 суток — навсегда); `revoke_messages` игнорируется. `unbanChatMember` снимает бан; без `only_if_banned` участника, который сейчас в чате, удаляет (как в Telegram). `pinChatMessage(chat_id, message_id)` — в группе/канале только бот-админ, в личке с человеком можно; `disable_notification` игнорируется. В Spiritus закреплено одно сообщение: `unpinChatMessage` без `message_id` и `unpinAllChatMessages` снимают его, с `message_id` — только если совпадает, иначе `true` без действия |
| Ограничения участника | `restrictChatMember(chat_id, user_id, permissions, use_independent_chat_permissions, until_date)` (#752) | Те же правила, что у `banChatMember`: бот — админ группы/канала (иначе 400 `not enough rights to manage the chat`), владелец чата — 400 `can't restrict chat owner`, админ-цель — только если бот владелец, не участник — 400 `user is not a member of this chat`. Участник остаётся в чате. Права Spiritus — четыре группы: писать (`can_send_messages`), **медиа** (`can_send_photos`/`videos`/`audios`/`documents`/`voice_notes`/`video_notes` сворачиваются в одно: хоть одно `false` — запрещены вложения, голосовые, кружки и контакты), опросы (`can_send_polls`), стикеры/GIF/inline (`can_send_other_messages`; `can_add_web_page_previews` игнорируется). Не указанное право = `false`, как в Telegram; без `use_independent_chat_permissions` любое из media/polls/other включает и `can_send_messages`. Ограниченный получает 403 `restricted: …` при отправке, пересылке, отложенном сообщении, опросе, inline-результате, **правке и реакции** (оба — при `can_send_messages=false`; в Telegram реакции не ограничиваются — осознанное отличие). Полный набор прав снимает ограничение; `until_date` — как у бана (раньше 30 с / позже 366 суток / `0` — навсегда), истёкшее снимается само. `getChatMember` отдаёт `restricted` с `can_send_*` (медиа-поля разворачиваются из одного права), `is_member: true`, `until_date`. Ботам-админам при `allowed_updates` приходит `chat_member` `member→restricted` и `restricted→member` (в `old_chat_member` ограниченного права неизвестны — все `false`) |
| Заглушки | `setChatMenuButton`, `setMyDefaultAdministratorRights` | отвечают `true`, ничего не делают |
| Альбомы и темы | `sendMediaGroup` (#750), `message_thread_id` в `sendMessage`/`send*`/`sendMediaGroup`/`sendPoll`/`copyMessage`/`forwardMessage` | поддержано, см. «Известные отличия» |
| Нет | `sendLocation`, `sendContact`, `editMessageMedia`/`Caption`, платежи, игры, стикер-паки, управление темами (`createForumTopic` и др.), quiz-опросы, апдейты `poll`/`poll_answer` | `404 Not Found: method not supported by Spiritus` |

## Транспорт
- `GET` и `POST` на `/bot<token>/<method>`; параметры — в query, `application/x-www-form-urlencoded`, `multipart/form-data` или `application/json`. Структурные поля в form/multipart (`allowed_updates`, `results`) — JSON-строкой.
- Имя метода регистронезависимо.
- Успех: `200 {"ok":true,"result":...}`. Ошибка: HTTP-статус = `error_code`, тело `{"ok":false,"error_code":N,"description":"...","parameters"?}`.
- Неверный или отозванный токен: `401 Unauthorized` (проверка идёт раньше поиска метода). Хеш токена — SHA-256 hex, как в `BotTokenService`.
- Неизвестный метод: `404 Not Found: method not supported by Spiritus`.
- `GET /file/bot<token>/<file_path>`: отдаёт байты файла; `file_path` берётся из `getFile` (`<file_id>/<имя>`), читается только первый сегмент. Неверный токен — `401`, чужой или несуществующий файл — `400 wrong file_id`.
- nginx отдаёт сервису только `^/(file/)?bot\d+:`; ссылки веба `/bot/<username>` не затрагиваются.

## Методы
| Метод | Поведение |
|---|---|
| `getMe` | `User{id=users.tg_num, is_bot:true, first_name, username, can_join_groups, can_read_all_group_messages (= !privacy_mode), supports_inline_queries}` |
| `getUpdates` | `offset`, `limit` (1..100, по умолчанию 100), `timeout` (0..50), `allowed_updates` |
| `answerCallbackQuery` | `callback_query_id` (UUID из `callback_query.id`), `text`, `show_alert`, `url` -> очередь `bot-callback-answers`; `cache_time` игнорируется |
| `answerInlineQuery` | `inline_query_id`, `results` (массив), `cache_time`, `is_personal`, `next_offset`, `switch_pm_text`+`switch_pm_parameter` или `button{text,start_parameter}` -> очередь `bot-inline-answers` |
| `sendMessage` | `chat_id` (= `chats.tg_num`), `text`, `parse_mode` (HTML / MarkdownV2 / Markdown) или `entities` (переводятся в разметку Spiritus; разбор не удался — текст уходит как есть, без ошибки), `reply_markup` (`inline_keyboard` / `keyboard` / `remove_keyboard` / `force_reply`, иначе 400; до 8 КБ), `reply_to_message_id` или `reply_parameters.message_id`. Ответ — `Message{message_id=chat_seq, from=бот, chat{id,type}, date, text (без разметки), entities, reply_markup (inline)}`. Нет чата или чат SECRET — 400 `Bad Request: chat not found`; бот не участник или не может писать (канал) — 403 `Forbidden: …`; в личку, где человек ещё ничего не писал, — 403 `Forbidden: bot can't initiate conversation with a user`; заблокировавшему бота — 403 `Forbidden: bot was blocked by the user`; пустой текст — 400. Отправка идёт через внутренний API app, события и push — как у обычного сообщения |
| `setWebhook` | `url` (http/https, любой адрес, в т.ч. внутренний; пустой — удаление), `certificate` (multipart-файл или PEM-строка), `secret_token` (1-256, `[A-Za-z0-9_-]`, иначе 400), `allowed_updates`, `max_connections` (1..100, по умолчанию 40; хранится и отдаётся, параллельная доставка не реализована), `drop_pending_updates`. Подробности - раздел «Webhook» |
| `deleteWebhook` | очищает настройки webhook; `drop_pending_updates=true` ещё и удаляет очередь `bot_updates` |
| `getWebhookInfo` | `url`, `has_custom_certificate`, `pending_update_count` (число записей в `bot_updates`), `max_connections`, `allowed_updates`, `last_error_date`/`last_error_message` (только если была ошибка доставки) |
| `editMessageText` | `chat_id`, `message_id` (= chat_seq), `text`, `parse_mode`/`entities`, `reply_markup` (без него кнопки снимаются, как в Telegram). Ответ — `Message` с `edit_date`. Чужое сообщение — 400 `message can't be edited`, без изменений — 400 `message is not modified`, неизвестный id — 400 `message to edit not found`. `inline_message_id` не поддерживается |
| `editMessageReplyMarkup` | то же, меняются только кнопки (`reply_markup` не задан — кнопки сняты) |
| `deleteMessage` | `chat_id`, `message_id` -> `true`. Своё — всегда, чужое — только если бот админ группы или канала, иначе 400 `message can't be deleted`; неизвестный id — 400 `message to delete not found` |
| `sendChatAction` | любое `action` -> «печатает…» (`chat.typing`), `true` |
| `setMyCommands` / `getMyCommands` / `deleteMyCommands` | `commands` (до 100, `command` = `[a-z0-9_]{1,32}`, описание 1..256, иначе 400), `scope` (`default`, `all_*` -> для всех чатов; `chat`, `chat_administrators`, `chat_member` -> только этот чат), `language_code`. Команды видны в «/» приложения |
| `getChatMember` | `chat_id`, `user_id` -> `ChatMember` (`creator`/`administrator`/`member`/`left`; у `administrator` все `can_*` заполнены, в канале `can_post_messages`/`can_edit_messages` = `true`). Пользователь не в чате — `left`. Бот не участник, чат SECRET — 400 `chat not found`; неизвестный пользователь — 400 `user not found` (#698) |
| `getChatAdministrators` | `chat_id` -> `ChatMember[]`: владелец (`creator`) и администраторы (в канале — и «публикующие») (#698) |
| `getChatMemberCount` | `chat_id` -> число участников (#698) |
| `getChat` | `chat_id` -> `Chat{id, type, title или first_name/username}`; бот не участник или чат SECRET — 400 `chat not found` |
| `sendPhoto` / `sendDocument` / `sendVoice` / `sendVideo` / `sendAudio` / `sendSticker` | файл в поле `photo` / `document` / `voice` / `video` / `audio` / `sticker`: multipart-часть (до 50 МБ) или `attach://<часть>`, `file_id` (UUID вложения, см. «Файлы») или http(s)-URL. Плюс `chat_id`, `caption`+`parse_mode` или `caption_entities`, `reply_markup`, `reply_to_message_id`/`reply_parameters`, у `sendVoice` `duration` (по умолчанию 1). Ответ — `Message` с `photo[]` / `document` / `voice` / `video` / `audio` / `sticker` и `caption`/`caption_entities`. Отправка идёт так же, как `sendMessage` (права, 403, лимиты) |
| `getFile` | `file_id` -> `File{file_id, file_unique_id, file_size, file_path}`; скачать — `GET /file/bot<token>/<file_path>`. Чужой файл — 400 `wrong file_id` |
| `forwardMessage` | `chat_id`, `from_chat_id`, `message_id` (= chat_seq) -> `Message`. Бот должен быть участником обоих чатов (иначе, как и для SECRET, 400 `chat not found`); правила отправки те же, что у `sendMessage`. Пересланное сообщение несёт шапку «переслано» |
| `copyMessage` | те же параметры, плюс `caption`+`parse_mode`/`caption_entities` (заменяют исходный текст; пустой `caption` очищает) и `reply_markup`, `reply_to_message_id`. Ответ — `{message_id}`; шапки «переслано» нет, вложения копируются |
| `setMyName` / `getMyName` | `name` (1..64 символа) -> `users.display_name` бота (рассылается `user.updated`); `getMyName` -> `{name}` |
| `setMyDescription` / `getMyDescription` | `description` (до 512) -> `bots.description`; пусто или отсутствует — очистка; `getMyDescription` -> `{description}` |
| `setMyShortDescription` / `getMyShortDescription` | `short_description` (до 120) -> `bots.about`; `getMyShortDescription` -> `{short_description}` |
| `logOut` | снимает webhook (очередь `bot_updates` сохраняется), сбрасывает бэкофф доставки, завершает ждущие `getUpdates` пустым ответом, `true`. Токен остаётся рабочим |
| `close` | завершает ждущие `getUpdates` пустым ответом, сбрасывает состояние доставки (бэкофф, кеш TLS-клиента и повторный запуск); webhook остаётся, `true` |
| безвредные, всегда `{"ok":true,"result":true}` | `setChatMenuButton`, `setMyDefaultAdministratorRights` |

Остальное (платежи, опросы, редактирование медиа и др.) — `404`.

### Лимиты (#714)
`sendMessage`, `editMessageText`/`editMessageReplyMarkup`, `deleteMessage`, `sendChatAction`, команды, `answerCallbackQuery`, `answerInlineQuery`: ~30 запросов в секунду на бота; `sendMessage` дополнительно 1 в секунду на личный чат и 20 в минуту на группу или канал. Превышение — `429 {"ok":false,"error_code":429,"description":"Too Many Requests: retry after N","parameters":{"retry_after":N}}`, N — целое, >= 1. Окна скользящие, в памяти одного инстанса bot-api. `getUpdates` и `getMe` не ограничиваются. Попытка засчитывается до обращения к Spiritus: неудачный `sendMessage` (403/400/500) тоже тратит лимит.

### Файлы (#735)
- `file_id` = UUID вложения Spiritus (`attachments.id`), `file_unique_id` = тот же UUID без дефисов. `file_path` из `getFile` = `<file_id>/<имя файла>`.
- Доступ к файлу: бот загрузил его сам либо он участник (не SECRET) чата живого сообщения, в котором файл лежит. Иначе 400 `wrong file_id`. Отправка по `file_id` клонирует вложение для бота (как пересылка), исходный файл не меняется.
- Загрузка: multipart (до `spring.servlet.multipart.max-file-size` = 50 МБ, верхняя граница ещё и в админ-лимите app — при превышении 400 `file is too big`), по URL или `attach://`. Вид вложения выбирает метод: `sendPhoto` — картинка, `sendVoice` — голосовое, `sendVideo` — видео, `sendAudio` — аудио, `sendDocument` — документ; `sendSticker` с новым файлом сохраняет его картинкой (в ответе он всё равно `sticker`), со `file_id` стикера — стикером.
- Загрузка по URL выполняется в app (`SafeHttpFetcher`): только http/https без `userinfo`; адрес loopback, site-local, link-local, ULA, CGNAT, multicast и metadata (`169.254.169.254`) — 400 `wrong HTTP URL`. Редиректы выполняются вручную, адрес перепроверяется на каждом хопе, хопов не больше 3 (иначе 400). Лимиты: фото 5 МБ, остальное 20 МБ (400 `file is too big`), 30 с на весь запрос (400 `failed to get HTTP URL content`). Для `sendPhoto` тип ответа должен быть `image/*` (иначе 400 `wrong type of the web page content`).
- `width`/`height` у фото, видео и стикера всегда 0 (Spiritus размеров не хранит); у `video_note` `length` = 0.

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
| `message` | `Update.message` | личка с ботом и группы, где бот участник (#698: у группы `chat.type` = `group`, `chat.title`; **privacy mode** включён — боту приходят только `/cmd`, `/cmd@этотбот`, сообщения с `@этотбот` и ответы на сообщения бота; выключен (`/setprivacy`) или бот — администратор группы — приходит всё; свои сообщения бот не получает; `@ник` в тексте группы — entity `mention`); у сообщения с файлом — `photo[]`/`document`/`voice`/`video`/`audio`/`sticker`/`video_note` с `file_id` и `caption` вместо `text` (если вложений несколько — отдаётся первое); `message_id` = `messages.chat_seq`, `chat.id` = `chats.tg_num`, `chat.type` = `private`; `/команда` -> entity `bot_command`; `reply_markup`, `reply_to_message` (минимальный) |
| `channel_post` | `Update.channel_post` | #698: новый пост канала, где бот участник (любой роли); без `from`, есть `sender_chat` (канал), `chat.type` = `channel`; собственные посты бота не приходят |
| `my_chat_member` | `Update.my_chat_member` | #698: бота добавили в группу или канал, удалили (`kicked`), он вышел сам (`left`) или ему сменили роль. `old_chat_member`/`new_chat_member` со статусами `creator`/`administrator`/`member`/`left`/`kicked`; `chat{id,type,title}` (отсюда берётся `chat_id`), `from` — кто изменил |
| `message_reaction` | `Update.message_reaction` | #749: человек поставил, сменил или снял реакцию в личке с ботом или в группе, где бот владелец/админ. `chat`, `message_id`, `user`, `date`, `old_reaction[]`, `new_reaction[]` (`ReactionTypeEmoji`). Как в Telegram, приходит **только при явном** `allowed_updates` (без списка или с пустым — нет; то же для webhook). Реакции самого бота и реакции в каналах не доставляются |
| `edited_message` / `edited_channel_post` | `Update.edited_message`, `Update.edited_channel_post` | #748: человек правит своё сообщение в личке с ботом или в группе (правила privacy как у `message`); в канале — `edited_channel_post` (без `from`, есть `sender_chat`). То же `Message` + `edit_date`. Правки самого бота ему не приходят |
| `chat_member` | `Update.chat_member` | #748: у **не-бота** изменилось членство — добавлен, принял приглашение, вошёл по ссылке, удалён, вышел, сменилась роль, ban/unban, restrict (#752: `member`↔`restricted`). Приходит ботам-**администраторам** чата; `old_chat_member`/`new_chat_member` (`creator`/`administrator`/`member`/`left`/`kicked`), `from` — кто изменил. Как в Telegram, приходит **только при явном** `allowed_updates` (getUpdates и webhook; без списка или с пустым — нет) |
| `callback_query` | `Update.callback_query` | `id` = UUID колбэка (его же ждёт `answerCallbackQuery`), `message` — сообщение с кнопками, `chat_instance` = `chats.tg_num` |
| `inline_query` | `Update.inline_query` | `id` = UUID запроса, `chat_type` по типу чата |
| `chosen_inline_result` | `Update.chosen_inline_result` | `result_id`, `from`, `query` (`inline_message_id` нет) |

Пользователь: `id` = `users.tg_num`, `first_name` = `display_name`, `username`, `is_bot`.

## Формат inline-результатов
`answerInlineQuery.results` переводятся во внутренний формат app: `article` — `input_message_content.message_text` -> `message.text`, `reply_markup` -> `message.replyMarkup`; для остальных типов snake_case-поля превращаются в camelCase (`attachment_id` -> `attachmentId`, `sticker_id` -> `stickerId`, `thumb_attachment_id`). Внешних URL файлов нет: только вложения самого бота.

## Известные отличия от Telegram
- `sendMessage` и методы отправки файлов не поддерживают `disable_notification`, `protect_content`, `thumbnail`, `has_spoiler`.
- `sendMediaGroup` (#750): 2-10 элементов `InputMediaPhoto/Video/Document/Audio` (источник — `attach://`, URL или file_id); документы и аудио группируются только с себе подобными (иначе 400 `document can be grouped only with documents` / `audio can be grouped only with audio`), число элементов вне 2-10 — 400 `wrong number of media in the group…`, неизвестный источник или отсутствующая `attach://`-часть — 400 `wrong file identifier/HTTP URL specified`. Расхождение с Telegram: альбом — **одно** сообщение Spiritus с N вложениями (сетка в приложении), поэтому ответ — массив из N `Message` с **общим** `message_id` и `media_group_id`, а `deleteMessage`/`editMessageCaption`-подобные действия по любому элементу касаются всего альбома. Подпись берётся с первого элемента, где она задана (у Spiritus одна подпись на сообщение). Лимит запросов списывается один раз за вызов.
- `message_thread_id` (#750) — номер темы форума внутри чата (`chat_topics.thread_num`, у General он равен 1, как в Telegram). Несуществующая/удалённая/чужая тема или чат не форум — 400 `message thread not found`, закрытая тема — 400 `TOPIC_CLOSED` (закрытая тема пишет только её автор и администраторы). В ответе `message_thread_id` и `is_topic_message=true` (у General их нет). Во входящих `message`/`callback_query.message` из темы приходят `message_thread_id` и `is_topic_message`, в `chat` форума — `is_forum=true`. Управление темами (`createForumTopic` и т.п.) не поддержано.
- `language_code` в `setMyName`/`setMyDescription`/`setMyShortDescription` (#735): локализаций в Spiritus нет. С непустым `language_code` методы отвечают `true` и ничего не меняют; `getMyName`/`getMyDescription`/`getMyShortDescription` с любым `language_code` отдают значение по умолчанию. Это не касается `setMyCommands`/`getMyCommands`/`deleteMyCommands`, где язык работает.
- `logOut` не «выводит» бота на другой сервер и не блокирует токен на 10 минут (как в Telegram): токен остаётся рабочим, а `close` не закрывает процесс. Оба метода безопасны при повторном вызове.
- Параллельные `getUpdates` одного бота не конфликтуют (нет 409).
- Идентификаторы колбэков, inline-запросов и файлов — UUID-строки.
- `message` приходит в личке с ботом и в группах (по правилам privacy mode); пересылки и контакты боту пока не уходят. `edited_message`/`edited_channel_post` и `chat_member` — см. таблицу апдейтов (#748).
- Бота в группу или канал добавляет владелец чата выбором участника (как человека, без подтверждения — подтвердить некому); если у бота выключено «Присоединение к группам» (`can_join_groups`), ответ 403. Канал: роль «Администратор» (публикует) или «Подписчик» (только читает).
- Кеш ботов-участников группы обновляется сразу при изменении состава или роли; смена privacy mode у @botfather применяется до минуты.
- `forwardMessage`/`copyMessage` в личку с другим ботом не порождают у него `message` (как и пересылка людьми).
- У сообщения с несколькими вложениями в `message` уходит только первое; `width`/`height` у фото, видео и стикеров — 0 (размеры не хранятся).
- Лимит `sendMessage` в личке — строго 1 в секунду (скользящее окно), Telegram допускает короткие всплески: бот, отвечающий двумя сообщениями подряд, получит `429` с `retry_after`. Все четыре проверенные библиотеки разбирают его штатно (`RetryAfter` / `TelegramRetryAfter` / `429` в Telegraf и grammY), но повтор не делают — нужен свой ретрай или пауза.
- Текст с `parse_mode`/entities экранируется под разметку клиентов (`\_\_init\_\_` остаётся `__init__`, `--help` не станет подчёркиванием).

## Опросы и реакции (#749)

- `sendPoll` — `chat_id`, `question`, `options` (строки или `{text}`, 2..12), `is_anonymous` (по умолчанию `true`), `allows_multiple_answers`, ответ на сообщение; `type=quiz` и SECRET-чат — 400. Возвращает `Message` с `poll`. Лимиты — как у `sendMessage`.
- `stopPoll` — закрывает опрос бота; чужой или не опрос — 400 `message can't be stopped`.
- `setMessageReaction` — одна `ReactionTypeEmoji`; пустой массив или его отсутствие снимает реакцию, больше одной — 400 `REACTION_INVALID`, `custom_emoji`/`paid` — 400. Лимит только на бота (30/с). Клиенты видят реакцию бота как обычную.
