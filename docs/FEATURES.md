# Spiritus — функциональность, тесты и зоны риска

Состояние на 2026-12-24: **backend 1.36.1, Android 1.37.1** (versionCode 60). Номера — GitHub Issues/PR.
Документ отвечает на #407 «Какой функционал реализован».

Обозначения: 🤖 — есть автотест, 📸 — снимок экрана в Robolectric, ⚠️ — см. раздел «Зоны риска» в конце.
Почти всё Android-ное из последних релизов **не проверялось на реальном устройстве** — только сборка, юнит-тесты и Robolectric.

---

## 1. Платформа и инфраструктура

| Что | Где | Тесты |
|---|---|---|
| Бэкенд Spring Boot 3.4 (Java 21): REST, JWT, Flyway, гексагональная архитектура | `spiritus-app` | 🤖 `ApiContractTest`, `DomainInvariantsTest`, интеграционные `SpiritusFlow/V3Flow/V4Flow…IntegrationTest` |
| Реалтайм: RabbitMQ → `spiritus-notification` → SSE (`/api/events/stream`), presence в Redis | `spiritus-notification` | 🤖 `EventStreamServiceTest`, `ChatEventServiceTest`, `NotificationFlowIntegrationTest` |
| SSE-отправка в «полосах» (медленный клиент не тормозит остальных), prefetch 50 (#313) | `EventStreamService` | 🤖 `EventStreamLanesTest` ⚠️ |
| Медиа-воркер (превью, сжатие, ffmpeg) | `spiritus-media` | 🤖 `MediaProcessingWorkerTest` ⚠️ |
| Bot API, совместимый с Telegram: `/bot<token>/<method>` (порт 8083, nginx `^/(file/)?bot\d+:`), `getMe`, `getUpdates` (long polling, `bot_updates` 24 ч), `setWebhook`/`deleteWebhook`/`getWebhookInfo` (#713, пиннинг `certificate`), `answerCallbackQuery`/`answerInlineQuery` (#695, описание — `docs/BOT_API.md`), `sendMessage` (parse_mode/entities, `reply_markup`, ответ; #696), `editMessageText`/`editMessageReplyMarkup`/`deleteMessage`/`sendChatAction`/команды/`getChat` (#696), медиа `send*` + `getFile`, `forwardMessage`/`copyMessage`, `sendPoll`/`stopPoll`/`setMessageReaction` и апдейт `message_reaction` только при явном `allowed_updates` (#749), модерация `banChatMember`/`unbanChatMember`/`pinChatMessage`/`unpinChatMessage`/`unpinAllChatMessages`, `restrictChatMember` (права участника `chat_restrictions`, #752) и апдейты `edited_message`/`edited_channel_post`/`chat_member` (#748), `set/getMy*`, `logOut`/`close` (#735) через внутренний `/internal/bots/**` app с общим секретом и лимиты 30/с на бота, 1/с личка, 20/мин группа → 429 `retry_after` (#714) | `spiritus-bot-api` | 🤖 `TransportTest`, `SendMessageTest`, `BotMethodsTest`, `TgFormatTest`, `RateLimiterTest`, `AuthTest`, `GetMeTest`, `GetUpdatesTest`, `WebhookTest`, `UpdateMapperTest`, `AnswerPublishTest`, `BotPollTest`, `BotReactionTest`, `BotModerationTest`, `BotApiRabbitIntegrationTest` (#716, RabbitMQ в Testcontainers), app: `InternalBotApiTest`, `InternalBotActionsTest`, `InternalBotPollTest`, `ReactionBotEventTest`, `MessageBotEventTest`, `InternalBotModerationTest`, `BotRabbitRoundTripIntegrationTest` (#716); совместимость с python-telegram-bot, aiogram, Telegraf, grammY — `scripts/harness/bot-compat.sh`, workflow `bot-compat` (#736) ⚠️ |
| nginx: TLS (самоподписанный сертификат — штатно), gzip, веб и API на одном origin (#275) | `nginx/` | функционально проверено вручную |
| Сжатие ответов приложения (`server.compression`) | `spiritus-app` | — |
| CI: Maven + ffmpeg, Android unit + APK, веб, Docker-образы, проверка всех миграций в PostgreSQL 16 (`scripts/pgcheck`) | `.github/workflows` | — ⚠️ |
| Деплой: образы в GHCR, подписанный APK в Releases, автообновление сервера по таймеру | `release.yml`, `scripts/server-update.sh` | 🤖 `AppUpdaterNameTest` (контракт имени APK) |
| Очистка служебных данных раз в час: ключи идемпотентности, мёртвые сессии, брошенные дозагрузки (#313) | `RetentionJob` | 🤖 `RetentionIntegrationTest` |
| Очистка старых уведомлений (30 дней) | `NotificationRetentionJob` | — |
| Индексы под частые запросы (#313) | миграция `V20261224_3` | pgcheck |
| Кэш клиента для файлов: `Cache-Control`, `ETag`, 304 (#313) | `AttachmentController`, стикеры, аватарки | 🤖 `V4FlowIntegrationTest`, `AttachmentControllerRangeTest` |

## 2. Аккаунт, вход, безопасность

| Что | Тесты |
|---|---|
| Регистрация, вход, refresh-токены, выход со всех устройств | 🤖 `AuthServiceTest`, интеграционные |
| Системный аккаунт `@spiritus` (`kind=SYSTEM`, id `…0001`, вход под ним закрыт, имя зарезервировано): уведомление о новом входе (устройство, IP, место по офлайн-GeoIP DB-IP, время) с кнопками «Это я» / «Завершить этот сеанс», сообщение о выходе на всех устройствах, объявления `POST /api/admin/announce`, справка на ответ раз в сутки (#691); «Что нового» после обновления клиента (`POST /api/users/me/app-version`, склейка пропущенных версий, отписка кнопкой и переключателем, `GET/PATCH /api/users/me/notification-settings`, #697) ⚠️ | 🤖 `SystemAccountIntegrationTest`, `AuthServiceTest`, `MaxMindGeoIpAdapterTest`, `ReleaseNotesCatalogTest`, `ReleaseNotesServiceTest`, `ReleaseNotesIntegrationTest`, `AppVersionReportTest`, `appVersion.test.js` |
| `@botfather` (`kind=SYSTEM`, id `…0002`): `/newbot` (username `…bot`, до 20 ботов, флаг `botsCreationEnabled`), токен формата Telegram `<tg_num>:<35>` (в БД только хеш), `/mybots` с кнопками, `/token`, `/revoke`, `/set*`, `/deletebot`, `/cancel`, `/help`; отпечаток и `GET /api/server-cert.pem`; админ — `GET /api/admin/bots`, отзыв (#694) | 🤖 `BotFatherIntegrationTest`, `BotTokenServiceTest`, `ServerCertControllerTest` |
| Сессии устройств, завершение чужой сессии действует сразу (#252, кэш 30 с) | 🤖 `V3FlowIntegrationTest.sessionsAndSelfFlow` |
| Выбор сервера, приветствие, тихий TOFU-пиннинг сертификата (первое подключение — молча, подмена — обрыв) | 🤖 `ServerUrlTest`, `CertMonitorTest`, `StartupTest` |
| Запрет скриншотов в секретных чатах (FLAG_SECURE) | 🤖 `SecureChatTest` |
| Журнал отладки и «Отправить логи» (#87) | 🤖 `AppLogTest` |
| Ручная и автоматическая проверка обновлений (#127); фоновое скачивание APK через WorkManager с уведомлением-прогрессом, плашкой в списке чатов, докачкой по Range и проверкой размера (#597) | 🤖 `AppUpdaterNameTest`, `UpdateDownloadLogicTest`; 👆 SMOKE U4 |
| Мультиаккаунт (пара serverId+userId): список, один активный, переключение, выход = удаление аккаунта, сессии и E2EE-ключи по аккаунту (#492) | 🤖 `AccountStoreTest`, `SessionStoreMigrationTest`, `StartupTest` |

## 3. Профиль и контакты

| Что | Тесты |
|---|---|
| Профиль: имя, ник, описание, аватарка с кадрированием | 🤖 `UserServiceTest` |
| История фото профиля, листание, «Сделать основным», удаление (#331) | 🤖 `SpiritusFlowIntegrationTest` |
| Приватность фото: всем / никому + исключения (люди, участники чатов), публичное фото для остальных (#332) | 🤖 `V3FlowIntegrationTest.avatarPrivacyFlow` |
| Своё имя и фото для контакта, видимые только мне (#333) | 🤖 `V3FlowIntegrationTest.contactOverridesFlow` |
| «В сети» / «был(а)…», присутствие пачкой | 🤖 `UserServiceTest` |
| Поиск людей по нику | 🤖 `UserServiceTest` |
| «Сейчас слушаю» (#334, #573): статус из медиасессий Android в Redis (TTL 60 с), собеседник видит смену/пропажу трека в шапке DIRECT-чата по `user.updated` без перезагрузки; видимость — по приватности фото (#332); флаг — на аккаунт | 🤖 `NowPlayingIntegrationTest`, `NowPlayingTrackerTest` |

## 4. Чаты

| Что | Тесты |
|---|---|
| Личные, группы, каналы, «Избранное», секретные чаты (E2EE: X25519 + HKDF + AES-256-GCM, самоудаление) | 🤖 `ChatServiceTest`, `SecretCryptoTest`, `SecretSessionTest` |
| Список чатов на RecyclerView, кэш (Room) и офлайн-режим, очередь исходящих (#31, #100) | 🤖 `ChatCacheCodecTest`, `OutboxCodecTest`, `TimelineMergeTest` |
| Папки чатов, свайп между папками (#299, #352) | 🤖 `FolderSwipeTest`, `V3FlowIntegrationTest.chatFoldersFlow` |
| Закрепление чатов (до 10, #254) и сообщений, mute, настройки уведомлений чата (#7, #85) | 🤖 `ChatServiceTest` |
| Выход и удаление группы/канала (#72) | 🤖 интеграционные |
| Галочки прочтения в списке; в каналах их нет (#300) | 🤖 `ChatListTicksTest` |
| «Печатает…» | 🤖 `ChatTypingTest` |
| Черновики (#258) | 🤖 `DraftsTest` |
| Каналы: комментарии к постам, строка «Комментарии» в ленте (#45, #83) | 🤖 `CommentThreadsTest` |
| Каналы: реакции на пост анонимны (кто поставил — только админы), счётчик просмотров (#404) | 🤖 `V3FlowIntegrationTest.channelReactionsAnonymousAndViews`, `ChannelPostTest`, 📸 `ChatSnapshotTest.channel` ⚠️ |
| Модераторы групп/каналов удаляют чужие сообщения (#274) | 🤖 `CanDeleteMessageTest`, `V3FlowIntegrationTest.moderatorsDeleteOthersMessages` |
| Открытие чата на первом непрочитанном (#349) | 🤖 `FirstUnreadTest` |
| Прочтение не отмечается при заблокированном экране (#326) | 🤖 `ReadGateTest` |
| Ссылки-приглашения в группы и каналы: срок, лимит, отзыв, QR, deep link `spiritus://join/<токен>`, диалог превью (#30) ⚠️ | 🤖 `InviteLinkTest`, `InviteLinkServiceTest`, `V3FlowIntegrationTest.inviteLinkFlow`, `InviteLinkParseTest` |
| Адресная карточка-приглашение в личке: «Подписаться/Вступить» и «Отклонить» только адресату, статусы, срок 7 дней (#572) ⚠️ | 🤖 `V3FlowIntegrationTest.chatInviteCardFlow`, `ChatServiceTest`, `InviteCardLogicTest`, `InviteBubbleTest`, `ChatSnapshotTest`; 👤 T13b |
| Бабл-контакт «Поделиться профилем» в чат: `contactUserId` → `MessageResponse.contact` (имя и аватар под получателя с учётом override и приватности), «Написать» и «Добавить в контакты», в SECRET запрещено (403). Только Android, в вебе — текст `@ник` (#586) ⚠️ | 🤖 `V3FlowIntegrationTest.contactCardFlow`, `MessageServiceTest`, `ContactCardLogicTest`, `ContactBubbleTest`, `ChatSnapshotTest`; 👤 T13c |
| Глобальный поиск, поиск в чате, хэштеги | 🤖 `HashtagsTest` |
| Темы (форумы) в группах: флаг форума, темы с «General», лента и прочтение по теме, событие `chat.topics` (бэкенд #424); Android (#577) — переключатель «Темы» в ChatInfo, список тем, лента и отправка в тему, управление по правам; веб — #578, #579; mute отдельной темы (`PATCH …/topics/{id}/notifications`, серый счётчик) и черновик по теме на Android (#621) ⚠️ | 🤖 `ForumTopicsIntegrationTest`, `ChatTopicServiceTest`, `TopicsTest` (Android) |

## 5. Сообщения

| Что | Тесты |
|---|---|
| Текст со стилями (жирный, курсив, код, спойлер, цитата, ссылки), поле ввода со стилями без маркеров (#148, #243) | 🤖 `TextStylesTest`, `RichMarkdownTest`, `TextFormatOpsTest`, `CodeHighlightTest` |
| Спойлеры: мерцание, проявление по тапу, скрытие в превью (#368) | 🤖 `SpoilerPreviewTest` |
| Ответ, цитата, цитата фрагмента из выделенного текста (#8, #160, #324); фрагмент чужого сообщения хранится на сервере (`quoteText`/`quoteOffset`), переход подсвечивает фрагмент ~3 с, длинные цитаты (> 4 строк) сворачиваются ⚠️ | 🤖 `MessageQuoteTest`, `QuoteCollapseTest`, `QuoteHighlightTest`, `MessageTextSelectionTest`, `MessageServiceTest` |
| Цитата ответа на всю ширину пузыря (#402) | 📸 `ChatSnapshotTest.bubbles` |
| Правка в поле ввода (#288), удаление, пересылка, мультивыбор (#10) | 🤖 `ChatSelectionTest`, `MessageServiceTest` |
| Реакции: быстрые, полная сетка, кто поставил (#9, #59) | 🤖 `ReactionsTest`, `ReactionServiceTest` |
| Капсулы реакций внутри пузыря: эмодзи и аватарки поставивших (до 3) или число (#408) | 🤖 `V3FlowIntegrationTest.channelReactionsAnonymousAndViews`, 📸 `ChatSnapshotTest.group` |
| Упоминания @ник с подсказками (#25, #27) | 🤖 `MentionParserTest`, `MentionsLogicTest` |
| Меню сообщения с анимацией (#295); при открытой клавиатуре — у настоящего места сообщения (#366, #403); сообщение на месте, панели в свободном месте, размытие фона на API 31+ (#260) | 🤖 `LayoutSettleTest`, `MessageMenuLayoutTest` ⚠️ |
| Длинные сообщения делятся на части | 🤖 `MessageSplitTest` |
| Неподдерживаемые типы — заглушка | 🤖 `UnsupportedMessageTest` |
| Опросы и списки задач (#327) | 🤖 `PollFlowIntegrationTest`, `PollPercentsTest`, 📸 `ChatSnapshotTest.polls` |
| Отложенные сообщения, бэкенд (#26): планировщик 30 с, CRUD | 🤖 `ScheduledMessageIntegrationTest` (срабатывание по таймеру — только руками) |
| Свои смайлики (наборы эмодзи) в тексте (#319) | 🤖 `CustomEmojiTest`, `EmojiPackIntegrationTest` (имя, несколько эмодзи, ключевые слова, фильтр `kind` — #457; #481 — редактор с именем/эмодзи/словами, 160×160) |
| Боты на Android, часть A (#692, только при `features.bots`): значки бот/SYSTEM (`NameBadge`), без presence и звонка у ботов, inline-кнопки (`core/ReplyMarkup`, `BotButtonsView`: callback, url с подтверждением, copy_text), «via @bot», команды «/» (`BotCommandsPanel`, `/cmd@bot` в группе), карточка «Начать» (`BotStartCard`), deep-link `spiritus://bot/<u>?start=` (`BotLinkParse`). Reply-клавиатура — #708. Inline-режим (#709): `@bot запрос` в поле → `InlineController` (debounce 400 мс, кеш `inlineBot`, «Ещё») + `InlinePanelView`, тап → прямой `inlineSend` («via @bot»); кнопки `switch_inline_query[_current_chat]` (`BotButton.SwitchInline`, `Dest.InlinePicker`); режим панели — `composerPanelMode` | 🤖 `InlineQueryTest`, `ReplyMarkupParseTest`, `BotLinkParseTest`, `BotCommandFilterTest`, `BotFeatureGateTest`, `BotButtonsViewTest`, `BotEntitiesParseTest`, 📸 `BotSnapshotTest`; смоук AB0–AB5, AI1 |

## 6. Медиа

| Что | Тесты |
|---|---|
| Фото и видео, сетка альбома, просмотр с зумом, закрытие свайпом вверх/вниз, тап прячет элементы (#345, #365) | 🤖 `ImageGridLayoutTest`, `ViewerChromeTest`, `VideoPlayerOverlayTest` |
| Пикер вложений без мерцания, лист закрывается свайпом вниз (#307, #321) | 🤖 `SheetDragTest`, `GalleryDurationTest` |
| Редактор фото | 🤖 `PhotoEditLogicTest` |
| Файлы, музыка с карточкой трека (#329) | 🤖 `TrackTitleTest`, 📸 `ChatSnapshotTest.music` |
| Возобновляемая загрузка частями, Range-скачивание (#84) | 🤖 `AttachmentControllerRangeTest`, `V4FlowIntegrationTest` |
| Автозагрузка медиа и экран «Память» (#24) | 🤖 `MediaAutoDownloadTest`, `StorageStatsTest` |
| Голосовые: волна, скорость, мини-плеер вне чата (#330) | 🤖 `WaveformCodecTest`, `VoicePlayerSpeedTest` |
| Прослушивание голосовых видно отправителю (#351) | 🤖 `VoiceListenIntegrationTest` |
| Расшифровка голосовых (OpenAI-совместимый сервис, #371), текст на всю ширину пузыря (#402) | 🤖 `TranscriptionIntegrationTest` (сервис — заглушка), 📸 `ChatSnapshotTest.voiceTranscript` ⚠️ |
| Запись голосовых: замок свайпом вверх (липкий, 64 dp), пауза, выбор микрофона (#350, #390) | 🤖 `RecordLockTest`, `MicSourceTest` ⚠️ |
| Кружки: запись (CameraX), смена камеры, предпросмотр, обрезка (#84, #14) | 🤖 `VideoTrimTest` ⚠️ |

## 7. Стикеры

| Что | Тесты |
|---|---|
| Паки стикеров: свои и публичные, установка (#13) | 🤖 `StickerPackServiceTest`, `V4FlowIntegrationTest` |
| Редактор стикера из любой картинки, WebP с прозрачностью, GIF-стикеры | 🤖 `StickerEditorLogicTest`, `GifCodecTest`, `StickerFileTest` |
| Подсказки стикеров по эмодзи и поиск по смайлику/названию (#317) | 🤖 `EmojiMatchTest`, `KeyboardStickersTest` |
| Панель эмодзи/стикеров/GIF, плавное переключение с клавиатурой (#257) | 🤖 `StickerSectionsTest`, `PreviewEmojiTest` ⚠️ |

## 8. Оформление

| Что | Тесты |
|---|---|
| Темы: Spiritus, Material You (dynamic), Material, vim-схемы; режим: системный / светлый / тёмный / по расписанию; размер текста (#5) | 🤖 `ThemeModeTest`, 📸 `KitSnapshotTest` |
| Фон чатов: общий и свой для чата — цвет, градиент, картинка, размытие, затемнение; «Поделиться» (#318) | 🤖 `ChatBackgroundSpecTest` |
| Фон «по размеру экрана» — не сжимается при клавиатуре (#401) | 🤖 `BackgroundFixedTest` ⚠️ |
| Фон канала/группы от администратора для всех, отключаемый участником (#405) | 🤖 `V3FlowIntegrationTest.channelWallpaperFlow`, `ChatWallpaperResolveTest` ⚠️ |
| Иконка приложения на выбор: стандартная / минималистичная, тематическая (Monet) совпадает (#338, #395) | 🤖 `AppIconTest`, `ThemedIconTest` ⚠️ |
| Телефон: нижняя панель-док с переезжающей таблеткой (#267, #310); планшет: rail + список + чат (#292) | 🤖 `StartupTest` (телефон и планшет), `SwipeBackTest`, `MainNavTest` |

## 9. Уведомления

| Что | Тесты |
|---|---|
| Foreground-сервис SSE с системными уведомлениями, группировка по чатам | 🤖 `MessageNotificationGroupTest` |
| UnifiedPush без вечного демона (#11) | 🤖 `PushServiceTest`, `PushPingTest` |
| Уведомления о новом сообщении — пачкой, отправка после коммита (#313) | 🤖 `NotificationServiceTest` ⚠️ |
| Звонки 1:1, бэкенд: состояния RINGING→ACTIVE→ENDED, сигналинг REST + SSE `call.*`, таймаут 45 с, BUSY, бабл итога (`MessageResponse.call`), история `GET /api/calls`, приватность «Кто может звонить» (#465). UI нет | 🤖 `CallFlowIntegrationTest`, `CallPrivacyIntegrationTest`, `CallEventServiceTest` ⚠️ |
| Звонки 1:1, Android: голосовой звонок на WebRTC (`stream-webrtc-android`, только ARM ABI) из шапки DIRECT-чата, `CallManager` + машина состояний, экран звонка, полоска «Вернуться к звонку», foreground-сервис `phoneCall|microphone`, выбор аудиомаршрута, датчик приближения, ICE restart (25 с → FAILED), бабл `message.call`; входящий (#467/#468): экран при открытом приложении, `CallStyle`-уведомление с full-screen intent на блокировке/heads-up, рингтон и вибрация (`CallRinger`, настройки «Звонки»), локальный дедлайн 60 с, «Пропущенный звонок»; видео (#469): камера вкл/выкл без ренеготиации (видео m-line и negotiated DataChannel `ctl` в первом offer), смена камеры, миниатюра с прилипанием к углам и обменом местами, `{"cam":…}` по DataChannel, PiP | 🤖 `CallStateMachineTest`, `PipCornerTest`, `CallVideoStateTest`, `RingPolicyTest`, `CallNotifyLogicTest`, `AudioRouteLogicTest`, `IceServerMappingTest`, `SseCallParseTest`; 👤 SMOKE C1–C12 ⚠️ |

## 10. Веб-клиент (вторичный)

Чаты, сообщения, вложения, опросы (`Poll.jsx`), свои смайлики (`CustomEmoji.jsx`), стили текста. Фоны чатов, кружки и большинство настроек **не поддерживаются**.
Эмодзи и стикеры (#463, этап 1): кнопка 🙂 и панель «Эмодзи | Стикеры» (`EmojiPanel.jsx`), поиск по словарю CLDR ru+en (`lib/emojiSearch.js`, словарь `public/emoji_dict.tsv` — копия asset Android, грузится лениво), строка подсказок и автозамена только на пробеле (`lib/emojiSuggest.js`, #498), недавние/оттенок/переключатели в localStorage (`lib/emojiPrefs.js`), отправка стикера `POST …/messages { stickerId }`. Не сделано (этап 2): управление паками, каталог, подсказки стикеров, GIF.
Устройства (#550): Настройки → «Устройства» (`SessionsManager.jsx`, `lib/sessions.js`) — список сессий, завершение с подтверждением, «Выйти на всех устройствах»; только в браузере не проверено (смоук W3).
Боты (#693, только при `features().bots`): значки «бот»/служебный, карточка «Начать» (`BotStartCard.jsx`), inline-кнопки и reply-клавиатура (`BotKeyboard.jsx`, `lib/botMarkup.js`), меню команд и подсказки `/` (`BotCommands.jsx`), inline-режим `@bot запрос` (`InlineResults.jsx`, `lib/inlineQuery.js`), deep-link `/bot/<username>?start=…` (`lib/botLink.js`). Версия клиента и отписка от «Что нового» — в #697. Смоук WB1–WB6.
Тесты: 🤖 `textStyles.test.js`, `emojiSearch.test.js`, `emojiSuggest.test.js`, `sessions.test.js`, `botMarkup/botLink/inlineQuery/botUi.test.js`; остальное — только `npm run build` и смоук W1/W2/W3, WB1–WB6.

---

## Тесты: сводка

| Модуль | Тестов (`@Test`) | Как запускать |
|---|---|---|
| `spiritus-app` | ~125 (юнит + интеграционные на H2) | `mvn -pl spiritus-app test` |
| `spiritus-notification` | 22 | `mvn -pl spiritus-notification test` |
| `spiritus-media` | 3 | `mvn -pl spiritus-media test` |
| Миграции в PostgreSQL 16 | 28 миграций | `scripts/pgcheck` (и в CI) |
| Android (JVM + Robolectric) | 357, из них ~12 снимков экрана | `./gradlew testDebugUnitTest` (`-Psnapshots=1` — PNG в `app/build/snapshots`) |
| Веб | 1 файл | `npm test` / `npm run build` |

Что **не покрыто автотестами вообще**: настоящие камера и микрофон, жесты на устройстве (свайпы, анимации клавиатуры), реальные лаунчеры, nginx-конфиг, Docker/деплой, настоящий Whisper, push-дистрибьюторы, производительность под нагрузкой.

---

## ⚠️ Зоны риска

Отсортировано по моей оценке серьёзности. «Подтверждено» — посмотрел код и уверен; «подозреваю» — вероятная проблема, требует проверки.

### `chat_seq` и блокировка строки чата (#690)
Каждый insert сообщения (`MessageRepositoryAdapter`) берёт номер из `chats.message_seq`: UPDATE строки `chats` держит блокировку до коммита отправки. В активных группах отправки сериализуются; возможен дедлок с транзакциями «сначала `users`, потом чат» (звонки с `lockForUpdate`). Миграция `V20261231_3` бэкфиллит всю `messages` и строит `UNIQUE(chat_id, chat_seq)` одной транзакцией — простой на время деплоя. Подозреваю, на PG под нагрузкой не проверено. Callback-кнопки (`BotCallbackService`) без ограничения частоты — до #695.

### Уведомления от `@spiritus` (#691)
Каждый `login` после коммита создаёт DIRECT-чат с `@spiritus` и непрочитанное (тесты отключают флагом `spiritus.system.login-notice.enabled=false`). Ошибка уведомления на вход не влияет. Объявления (`/api/admin/announce`) идут фоном, батчами по 500, по одному чату на пользователя — на больших базах нагрузка на БД и push; не проверено на PG под нагрузкой. GeoIP — база DB-IP Lite из образа (`DBIP_MONTH`), без неё место просто не указывается. Смена пароля (#704, `POST /api/users/me/password`): неверный текущий — 400 `err_wrong_password` (не 401, чтобы клиенты не ушли в refresh/выход); отзываются все сеансы, кроме sid из JWT (токен без sid — отзываются все, включая текущий), затем `sessionStatus.clear()`. После коммита `PasswordChanged` → `SystemNotifier.passwordChanged()`; `AllSessionsRevoked` не публикуется. Другие устройства получают 401 на следующем запросе (`JwtAuthenticationFilter` сверяет сеанс через `SessionStatusCache`) и refresh у них тоже 401.

«Что нового» (#697): заметки — `spiritus-app/src/main/resources/release-notes/<версия>.md` в образе; без файла для новой версии сообщения нет. Учёт — `release_note_deliveries` (версия, доставленная на любой платформе, не повторяется); параллельные отчёты одного пользователя сериализует `SELECT … FOR UPDATE` строки `users` — на H2, на Postgres под гонкой не проверено. Для `web` текущей считается новейшая версия каталога; веб шлёт отчёт не чаще раза в сутки на пользователя. Отписка (`users.release_notes_optout`, кнопка `rn:optout`, переключатели Android/веб) уведомления о входе не отключает; пока отписан — версии помечаются доставленными. На устройстве и в браузере не проверено (смоук S5, W4).

### @botfather и токены ботов (#694)
В таблице `bots` — только SHA-256 токена и префикс, но открытый токен остаётся в тексте сообщения @botfather и в `copy_text` кнопки (как в Telegram): он проходит через `messages.body`, RabbitMQ/SSE и, вероятно, превью push-уведомления. `/token` токен не показывает — только `/revoke`. Админский отзыв (`POST /api/admin/bots/{id}/revoke`) не блокирует бота: владелец может перевыпустить токен. `/deletebot` удаляет строку `bots`, а пользователь-бот остаётся с ником `deleted<N>bot` (FK сообщений). Сертификат для `/api/server-cert.pem` монтируется в `spiritus-app` одним файлом `nginx/certs/server.crt`; нет файла — ссылка и отпечаток в ответах опускаются. Callback-кнопки botfather — префикс `bf:`; `SessionCallbackHandler` берёт только кнопки `@spiritus`.

### Сервис `spiritus-bot-api` (#695)
`MessageService` на каждое сообщение в DIRECT проверяет «собеседник — бот» по кешам в памяти: собеседник чата и множество id ботов (`BotRepositoryAdapter.isBot`, сброс при save/delete). Если бот создан на другом инстансе app, этот инстанс узнает о нём только после своего save/delete или рестарта. `bot.update.message` уходит после коммита, сбой брокера только пишется в лог, обновление теряется. bot-api работает с общей БД без Flyway и жёстко завязан на `bots` (`token_hash`, `revoked_at`, `last_update_id`, `allowed_updates`, `webhook_*`), `users.tg_num` и `bot_updates`: переименования в app его ломают. Без потребителя очередь `bot-updates` раньше просто протухала (TTL 60 с); теперь callback и inline реально доходят до ботов. Webhook (#713): доставка последовательная по боту, `max_connections` не даёт параллелизма; бэкофф и номер попытки живут в памяти инстанса (после рестарта пауза сбрасывается); при заданном webhook `getUpdates` даёт 409; webhook на внутренний адрес разрешён намеренно (решение владельца), https с `certificate` доверяет только этому сертификату. `sendMessage` (#714) идёт в app через `/internal/bots/**` с общим секретом `BOT_INTERNAL_SECRET` (отдельная цепочка `SecurityConfig` `@Order(1)` без JWT; пустой секрет — app отвечает 403, bot-api — 500 «not configured»); снаружи путь закрыт nginx (404). Волна A (#696): `BotActionPolicy` (app) — бот не пишет первым в личку, не пишет заблокировавшему (`UserBlockPolicy`, пока заглушка), SECRET для бота «не найден»; `MessageService.editByBot/deleteByBot` и новая перегрузка `sendMessage` с `replyMarkup` — горячий путь отправки, `editOwn` лишь вынес общие запреты в помощник. Кнопки от Bot API теперь реально доходят до клиентов (зоны риска «Боты на Android/веб»). `TgFormat` переводит HTML/MarkdownV2/Markdown/entities в разметку клиентов; маркеры в обычном тексте без `parse_mode` интерпретируются клиентом как раньше. Лимиты bot-api — скользящие окна в памяти одного инстанса (при нескольких инстансах лимит умножается, после рестарта сбрасывается), попытка списывается до вызова app. Медиа (#735): загрузка по URL идёт из app через `SafeHttpFetcher` (публичные адреса, каждый хоп перепроверяется, соединение — с проверенным IP); файлы целиком в памяти (до 50 МБ на запрос), байты при отправке ходят app → bot-api → app; `file_id` — клон вложения с общим `storageKey` (как при пересылке): удаление непривязанного клона не должно удалять файл оригинала. Доступ к файлу — `AttachmentService.requireBotAccess` (загрузчик или участник не-SECRET чата). Совместимость (#736): до #736 ни одно обновление не доходило до ботов в настоящем стеке — `Jackson2JsonMessageConverter` bot-api шёл по `__TypeId__` с классом app (`BotUpdatePublisher$MessageUpdate`) и падал `ClassNotFoundException` (тесты публиковали свои типы и этого не видели); теперь `alwaysConvertToInferredType`. `ReactionService.react/unreact` (горячий путь реакций людей) после коммита публикует `bot.update.message_reaction` боту-собеседнику DIRECT или боту-админу GROUP (кеш ботов чата 60 с, без запросов при отсутствии ботов; каналы и реакции самих ботов не публикуются); в `getUpdates`/webhook `message_reaction` и `chat_member` скрыты без явного `allowed_updates` (очередь webhook читает без фильтра, иначе такие апдейты застревали бы). Новый тип события в `bot-updates` слушатель обязан принимать как `JsonNode`. Модерация (#748): `chat_bans` (V20270101_2) проверяется в `ChatService.addParticipant`, `InviteLinkService.join`, `ChatInviteService.accept` (один SELECT на вступление; истёкший бан удаляется при проверке); `MessageService.editOwn` (правки людей) после коммита маршрутизирует `edited_*` ботам, сбой брокера только в лог; `ChatService.publishMyChatMember` теперь на каждое изменение членства человека читает участников чата (поиск ботов-админов) — лишний запрос при создании группы/вступлении, когда `BotUpdatePublisher` и боты настроены; `chat_member` — только ботам-админам. Ограничения (#752): `ChatRestrictionPolicy` на горячем пути отправки/реакций/правки/пересылки — в GROUP/CHANNEL один SELECT по PK (DIRECT/SECRET без запроса), `ParticipantResponse.restrictions` батчем; реакции и правка запрещены при `can_send_messages=false` (в Telegram реакции не ограничиваются); Android не проверяет срок `untilDate` до перечитывания чата; тосты для GIF/опросов/голоса/кружков на вебе и опросов/GIF на Android не добавлены — сервер отвечает 403. Смоук B7 и aiogram-разбор `ChatMemberUpdated` руками; на PostgreSQL миграция проверена только `pgcheck`. `/file/bot…` сверяет декодированный путь (PTB шлёт `%3A`). Реальные библиотеки проверяет только `scripts/harness/bot-compat.sh` / workflow `bot-compat` (не обязательный, только на PR, затрагивающих ботов).

### Ленивый touch `chats.updated_at` (#575)

`MessageService` не пишет `chats.updated_at` на каждое сообщение: `ChatRepository.touchChatIfStale` — условный UPDATE (только если `updated_at` старше 5 с), пропущенное время догоняется хвостовым обновлением через 5 с (в памяти процесса; при рестарте в эти 5 с порядок может отстать до следующего сообщения). Порядок списка чатов отстаёт до ~5 с. Не вызывать `saveChat` со старым `Chat` в той же транзакции после отправки — перезапишет `updated_at`. Блокировка строки остаётся, но не чаще раза в 5 с на чат. На реальном Postgres под нагрузкой не проверено.

### «Сейчас слушаю» (#334, #573)

`user.updated` шлётся только при смене трека/снятии (продление раз в 30 с событий не даёт); после паузы клиент снимает статус через ~30 с (`PAUSE_GRACE_MS`), если приложение убито — статус гаснет по TTL 60 с без события, у собеседника до перечитывания чата трек может висеть. `nowPlaying` не кэшируется на Android (`ChatCacheCodec`). Флаг хранится на аккаунт (ключ DataStore `now_playing_a_<accountId>`); старое глобальное значение не переносилось — один раз включить заново. Отзыв доступа к уведомлениям сбрасывает флаг. Приватность проверяется на обоих путях: `GET /users/{id}` и участники чата (`ApiMapper`). На устройстве не проверено.

### Высокий приоритет

1. ~~**Анонимность реакций в каналах обходилась через SSE**~~ — **исправлено в #408**. Событие `message.reactions` несло `actorId` поставившего и уходило всем подписчикам; теперь для постов канала в нём автор поста. Нашёл при составлении этого документа — стоит проверить, нет ли похожих утечек в других событиях (`chat.read` в каналах тоже несёт id читателя).
2. **Запасной путь при гонке уведомлений не работает** (подтверждено, #313 ч.3). У уведомлений id задаётся заранее, поэтому `saveAll` делает `merge`, и вставка происходит при flush или коммите, а не в `try`. При одновременной повторной доставке одного события вся транзакция откатится, сообщение уйдёт на повторную доставку. Данные не потеряются, но в логах будут ошибки, а уведомление придёт с задержкой. Тесты на H2 этого не ловят.
3. **Медиа-воркер держит транзакцию БД вокруг ffmpeg** (подтверждено, аудит #313 P0 #1, не исправлено). Соединение из пула может быть занято до ~15 минут на задачу, а файл целиком читается в память — большой файл может вызвать OOM.
4. **Room 3→4 очереди исходящих** (#160, подозреваю). `MIGRATION_3_4` добавляет `quoteText`/`quoteOffset` в `OutboxEntry`. Автотеста миграции нет (нет `room-testing`, `exportSchema=false`): если она сломана, очередь (#31) падает при старте после обновления. Проверять руками: офлайн-сообщение в очереди → обновление → отправка. В SECRET-чатах фрагмент на сервер не уходит (сервер отвечает 400), остаётся `> …` в зашифрованном теле.
5. **Кружки** (#399). Падение исправлено, но автотеста нет: в Robolectric у `TextureView` нет поверхности. Запись, предпросмотр и отправку кружка нужно проверить руками на 2–3 устройствах.
5. **Смена иконки через `activity-alias`** (#395). При обновлении до 1.36+ некоторые лаунчеры уберут ярлык с рабочего стола. На устройствах с «странными» лаунчерами (MIUI, One UI) переключение иконки может применяться с задержкой.

### Средний

6. **Просмотры поста завышаются** (подозреваю, #404). Просмотр — это `readCount` по `lastReadAt`. Подписчик, вступивший в канал позже, после первого прочтения «просмотрит» все старые посты. Для честных просмотров нужна отдельная таблица просмотров.
7. **Большие каналы и `readStats`** (подозреваю). На каждую страницу ленты загружаются все участники канала, и прочтения считаются в памяти по каждому сообщению. На канале с тысячами подписчиков это заметная нагрузка.
8. **Картинка фона канала может пропасть** (подозреваю, #405). Это неприкреплённое вложение администратора, и через `DELETE /api/attachments/{id}` (удаление неприкреплённого) он может случайно его удалить. Фон останется со ссылкой на несуществующий файл.
9. **Веб и анонимные реакции** (подозреваю, #404). Веб может запрашивать список поставивших реакцию на пост канала и получать 403 — не проверял, как он это покажет.
10. **SSE отбрасывает события при переполнении очереди полосы** (по замыслу, #313 ч.2). Клиент догрузит пропущенное при переподключении, но до этого правки и удаления могут быть не видны.
11. **Меню сообщения при клавиатуре** (#403). Если лента ещё не вернулась к полной высоте (например, открыта плашка ответа), меню открывается с задержкой ~0,1 с. Предельное ожидание — 0,8 с. Размытие фона (#260) ставится `OverlayHost` на соседей слоя оверлеев и снимается в `remove()`, когда не осталось оверлеев с `blurBehind`; если появится путь закрытия в обход `remove()`, экран останется мутным. Нижний отступ меню (24 dp) не учитывает панель навигации, в тесноте панели могут доходить до края экрана.
12. **Фон «по размеру экрана»** (#401). Если открыть чат с уже открытой клавиатурой, фон до её закрытия будет по «малой» высоте. В многооконном режиме при уменьшении высоты фон обрезается, а не сжимается.
13. **Анимации и жесты** (#257, #307, #310, #345, #390): плавность клавиатуры и панели, свайп листов, таблетка дока, замок записи. Всё это проверено только логикой и Robolectric, не пальцем.
14. **Выбор микрофона, Bluetooth-гарнитура** (#350). На реальных гарнитурах не проверялся.
15. **Расшифровка голосовых** (#371). С настоящим Whisper не проверялась, сервис в тестах заменён заглушкой.
18. **Ссылки-приглашения** (#30). Лимит держит условный `UPDATE … WHERE usage_count < usage_limit`, но параллельные вступления тестом не покрыты. Холодный старт по `spiritus://join/…` до входа и вступление вторым аккаунтом на устройстве не проверялись (смоук T13). Ссылка `https://<сервер>/join/…` внутри приложения перехватывается только для адреса текущего сервера; веб-страница `/join/<токен>` есть (#549, `JoinScreen`; SPA-fallback даёт `vite preview`), на устройстве/стенде не проверена. С #572 «Добавить участника» ссылку не создаёт: в личку уходит адресная карточка (`MessageResponse.invite`), принять/отклонить может только адресат (`/invite/accept|decline`). `body` карточки — название чата, поэтому пуш и превью в списке чатов показывают только название (без перевода «приглашает в…»). Пересланная копия — обычный текст. Два одновременных accept с разных устройств: второй может получить 500 на UNIQUE участника (повтор даёт 200). Реалтайм-обновление карточки и веб на устройстве не проверены (T13b).

19. **Смайлик: `emoji` против `emojis`** (#457). Поле `emoji` у стикера теперь равно первому элементу `emojis`; подсказки по эмодзи (#317, `StickerEmojiIndex`) у новых стикеров увидят только основной, пока UI не перейдёт на `emojis`. С #481 имя и эмодзи для смайлика обязательны (без них 400), запасные `emoji_<n>`/🙂 убраны; смайлики сохраняются 160×160, стикеры 512×512. Уникальность имени в паке проверяется только сервисом (гонка при параллельных загрузках).
21. **Мультиаккаунт: миграция сессий и общий кэш** (#492). Legacy-сессии (`s_<serverId>_*`) мигрируются по userId из закешированного профиля; если профиля в кэше нет — требуется повторный вход (решение владельца, проверить на устройстве). До #493 (изоляция данных) Room-кэш, outbox и push-регистрация общие для аккаунтов: список чатов может показывать данные прежнего аккаунта до перезагрузки с сети, исходящие из outbox могут уйти не от того аккаунта. На устройстве не проверено.

21. **Старые «шлейфящие» анимированные стикеры не перекодированы** (#499). Анимация кодируется `libwebp_anim` только у новых загрузок; уже загруженные кадры с наложением остаются как есть. Если в сборке ffmpeg нет `libwebp_anim`, адаптер пишет в лог предупреждение и кодирует `libwebp` (шлейф возможен). Анимированный WebP-вход на ffmpeg < 7 читается только через утилиты пакета `webp` (`webpmux`, `dwebp`): без них или при сбое — прямой ffmpeg, который анимацию не прочитает.

22. **Звонки 1:1** (#465). Доставка `call.*` RabbitMQ → SSE (очередь `spiritus.call-events`, TTL 30 с) не проверена вживую; сигналы offer/answer/ice адресуются конкретной SSE-сессии — если поток переподключился с новой сессией посреди звонка, сигналы потеряются. Гонки держат условные `UPDATE … WHERE status=…` и блокировка строк обоих пользователей при старте — на H2, не на Postgres. Блокировок пользователей в проекте нет — `UserBlockPolicy` пока заглушка. Таймаут фактически 45–50 с (период задачи 5 с). Повторный `POST /api/calls` с другого устройства того же звонящего вернёт звонок первого устройства (`callerSessionId` не его) — сигналы второго устройства получат 403. Android (#467): медиа WebRTC, TURN/TURNS, маршруты звука и foreground-сервис на 14+ не проверены на устройстве; реакция на GSM-звонок только через аудиофокус; свой sessionId берётся из claim `sid` JWT; x86-эмулятор APK не ставит (abiFilters). #468: full-screen intent, рингтон/вибрация и `setShowWhenLocked` на единственной `MainActivity` не проверены на устройстве (после звонка флаги снимаются на IDLE); #469: видео m-line и data m-line входят в первый offer — совместимость со старым клиентом (только аудио) и ICE restart не проверены на устройстве; камера освобождается при сворачивании/PiP (`paused`); PiP на единственной `MainActivity` не проверен на Android 8 и 12+; на 14+ право на full-screen intent может быть отозвано — тогда только heads-up; в режиме «фоновое соединение выключено» входящие в фоне не приходят. #604: у видео только потолок 1.5 Мбит/с и 30 к/с (`core/call/VideoTuning.kt`), пол битрейта и `setBitrate` из #584 убраны — подозревались в «мёртвом» видео на слабом канале; первые секунды картинка может быть мыльной; диагностика — строки `video in` в логе (кадры/потери/кодек); на устройстве не проверено. Главная причина «видео не воспроизводится» (#604, `fix/604-video-render`): `PeerConnection.getTransceivers()/getReceivers()/getSenders()` в libwebrtc делают `dispose()` обёрткам прошлого вызова вместе с треками (у `VideoTrack` снимаются sink'и) — **эти геттеры в `call/` не вызывать** (тест `WebRtcTrackGuardTest`), удалённые треки — из `Observer.onTrack`; обёртки из `onTrack` освобождает нативный observer в `pc.dispose()`, вручную не dispose'ить. Видео у обеих сторон и завершение звонка без abort на устройстве не проверены.

23. **Веб: поле ввода с автозаменой эмодзи** (#463). `textarea` управляемая: автозамена идёт в `onChange` только при вводе одного пробела, курсор восстанавливается через `useLayoutEffect`. Проверено лишь тестами чистых функций; вставка в середину текста, IME и Backspace после замены — только смоук W1 (не прогонялся). Паки грузятся один раз за сессию (N+1 запросов `stickerPackDetail`), новые с Android видны после перезагрузки.

### Низкий

16. **Тесты бэкенда идут на H2**, не на PostgreSQL. Миграции проверяются `pgcheck`, а нативные запросы — только на живом стеке.
17. **CI зависит от Maven Central.** Ответы 429 Too Many Requests лечатся перезапуском. Robolectric теперь офлайн, но при смене версии Robolectric или SDK нужно обновить координаты в `app/build.gradle.kts`.
18. **Ключ идемпотентности живёт 30 дней.** Если сообщение висит в очереди исходящих дольше (телефон офлайн месяц), повтор создаст дубль.
19. **Кэш файлов в браузере 30 дней.** После удаления сообщения файл может остаться в кэше браузера получателя.
20. **Веб заметно отстаёт от Android** по функциям (фоны, кружки, настройки, приватность). Часть отставания снята #631–#635: стикеры, просмотр изображений, превью ссылок, «Медиа +N», галочки прочтения, «Избранное», аватары бесед/каналов, вставка из буфера, PWA и единые иконки/звуки/анимации. Всё это проверено только тестами и сборкой, **в браузере не прогонялось**; service worker кэширует оболочку и может отдавать старую версию до обновления SW.
21. **Звонки Android (#522, #533):** SSE без демона на время звонка держит процесс-скоуп `AppContainer.inAppSse` (держатели UI/CALL; CALL берёт `CallForegroundService`), а не `MainViewModel` — смахивание/пересоздание Activity поток не рвут; двойной поток (держатель + демон) исключён `InAppSseLogic.shouldRun`. «Ответить» из уведомления несёт `callId` (`EXTRA_CALL_ID`), применяется только к тому же INCOMING, сбрасывается при ENDED этого звонка и через 15 с. На устройстве не проверено.
22. **Интеграция с системными звонками (#473, Telecom self-managed `ConnectionService`).** Выключатель в «Настройках звонков», по умолчанию **выключен** — пока выкл., путь звонка прежний. Включён: Telecom добавляется поверх текущего пути (`TelecomBridge` слушает состояние `CallManager`), `CallAudio` по-прежнему сам берёт фокус и маршрут — Telecom параллельно меняет аудиорежим, возможны конфликты звука/маршрута на оболочках (MIUI, Samsung, Huawei). Любая ошибка Telecom (исключение, `onCreate*Failed`, молчание 3 с) — фолбэк на прежний путь для текущего звонка. Глушение по удержанию (GSM) и по потере фокуса — раздельные флаги. PhoneAccount не снимается с регистрации при выключении. Работает ли «Кнопка питания завершает вызов» — не проверено. Ничего из этого не проверено на устройстве (SMOKE C13). Дальше: маршрутизация через `CallEndpoint`, включение по умолчанию, DND/Android Auto/часы.
23. **Темы в группах (#424, Android #577).** На Android лента темы держится только в памяти (Room-кэш сообщений чата в режиме темы не читается и не пишется), outbox несёт `topicId` (Room-миграция 4→5); тап по уведомлению из форума открывает общую ленту, отправка оттуда — в General. Старые клиенты видят группу-форум как обычную: все сообщения идут одной лентой, а отправка без `topicId` попадает в General (`topic_id IS NULL`). Фильтр по теме включается только явным `?topicId=`. Выборки по темам (последнее сообщение, непрочитанные) на PostgreSQL не прогонялись, тесты идут на H2. С #629 счётчик форума в списке чатов считается по границам тем (`countUnreadForumByChatIds`, батч), а прочтение темы публикует `chat.read` всем участникам — в больших форумах это лишние перезагрузки списка/ленты у клиентов; счётчик упоминаний форума по темам не учитывается (только общий `lastReadAt`). С #621 mute темы (`chat_topic_mutes`) проверяется в `spiritus-notification` на каждом сообщении форума (тема сообщения, `NULL` → General) и объединяется с mute чата; счётчик группы включает и замьюченные темы; веб mute темы пока не показывает. Запрос mute на PostgreSQL не прогонялся. С #750 у темы есть `thread_num` (номер внутри чата, General = 1; message_thread_id Bot API): выдаётся при создании под блокировкой строки чата, `spiritus-bot-api` читает `chat_topics` напрямую — колонку не переименовывать; нумерацию бэкфилла миграции на реальных данных PostgreSQL не прогоняли (pgcheck — пустая БД).
24. **Бабл-контакт (#586).** Сообщение-контакт хранит `messages.contact_user_id` (`ON DELETE SET NULL`: если пользователя удалили, остаётся текст `@ник`). `body = "@ник"` ставит сервер, его видят пуш, превью в списке чатов, старые клиенты и веб (веб бабл не рисует, решение владельца). Профили контактов грузятся батчем, а `inContacts` пока проверяется одним запросом на каждое сообщение-контакт. В SECRET контакт запрещён (403): шифровать userId нельзя, иначе сервер не подставит имя и аватар под получателя. В отложенных сообщениях контакт не поддерживается. «Добавить в контакты» обновляет карточку повторным чтением сообщения. На устройстве не проверено (T13c).
25. **Inline-режим ботов (#700, только сервер и контракт).** `GET /api/inline` публикует `inline_query` в `bot-updates` и ждёт `answerInlineQuery` из `bot-inline-answers` до 10 с; таймаут или бот без `inline_enabled` → `{results:[]}`. С #715 кеш ответов (TTL = `cache_time`) и реестр `queryId` (10 мин) лежат в Redis (`RedisInlineStore`, `spiritus.bots.store=redis`; в тестах — `memory`), рестарт и второй инстанс их не теряют; ожидание ответа бота (`pending`) по-прежнему в памяти инстанса, принявшего `GET /api/inline`. Redis недоступен → кеш = промах, регистрация `queryId` только в лог (send по нему даст 404), лимитер пропускает (fail-open). Лимиты частоты: callback 5/с и 60/мин на пользователя (в т.ч. SYSTEM-кнопки @spiritus/@botfather), inline 10/с и 120/мин на пару пользователь+бот → 429 `err_rate_limited`. С живым Redis (рестарт между query и send) не проверено. `resultId` со слэшем может не пройти как path-переменная превью. В списке чатов via-бот, не состоящий в чате, грузится отдельным запросом на сообщение. Rabbit-путь callback/inline покрыт интеграционными тестами на настоящем RabbitMQ (Testcontainers, #716; без Docker пропускаются), но не через nginx/TLS и не с живым aiogram-ботом — на стенде не проверен; UI — в #692/#693.
26. **Боты в вебе (#693).** Новые панели «/» и `@bot` встроены в композер: Esc/Enter перехватываются только при открытой панели — любая ошибка здесь ломает отправку (W1). Reply-клавиатура берётся из последнего сообщения бота в загруженной ленте: если оно не загружено (длинная история), клавиатуры нет. Inline-результаты нескольких страниц несут каждый свой `queryId`. `force_reply` — только placeholder. Описание бота — `botDescription` участника (#710), карточка «Начать» показывает его, если непустое. В браузере против сервера с ботом не проверено (WB1–WB6).
27. **Боты на Android (#692).** Inline-кнопки живут в `MessageView` (горячий путь ленты): `BotButtonsView` пересоздаёт кнопки только при смене рядов, при той же разметке лишь перекрашивает — нарушение даст скачки высоты/якоря (T1–T6). Панели «/», `@user` и inline `@bot q` взаимоисключающие: режим решает `composerPanelMode` в `renderMentions` (горячий путь `TextWatcher`; сеть только после debounce в отменяемом Job, протухшие ответы отбрасываются по поколению). Inline-отправка идёт прямым `inlineSend`, не через `repo.enqueue`: `queryId` живёт на сервере только в памяти, офлайн-очередь его потеряет. `Dest.InlinePicker` сериализует запрос в ключ стека (`FIELD_SEP` в тексте заменяется пробелом). Bot-ссылка из `MainActivity` ждёт `featuresLoaded`: если `GET /api/features` упал, ссылка не откроется до следующей загрузки features. Payload `?start=` снимается только после постановки `/start` в очередь; `payloadPrompted` защищает от дубля. Описание бота — `botDescription` (#710): `UserResponse`/`ParticipantResponse`, только у `kind == BOT`; в списках чатов грузится одним IN-запросом (`BotRepository.findDescriptions`), в поиске и контактах всегда `null`. На устройстве не проверено (AB0–AB5).

---

## Что дальше

- #313 — оставшиеся пункты аудита: медиа-воркер (п. 3), горячая строка `chats.updated_at`, лимиты загрузки в nginx, снапшот уведомлений одним событием, инфраструктура (P2).
- Ручной прогон на устройстве всего, что помечено ⚠️.
