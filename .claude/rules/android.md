---
paths:
  - "spiritus-android/**"
---

# Android (`ru.spiritus.android`) — правила, грабли

- **UI — классические View, Jetpack Compose удалён (#253).** Не добавлять Compose обратно и не смешивать: новый UI — на ките `ui/kit`.
- `MainActivity` — single activity, `singleTask`; deep-link в чат через extra `open_chat_id` → `pendingChatId`, «Поделиться» → `pendingShare`. Весь UI строит `ui/App.kt` (фазы LOADING/SERVER/WELCOME/AUTH/MAIN, тема, «Назад», deep-link, `launch(contract)` для ActivityResult, `requestPermissions` — запрос в момент действия).
- **Кит `ui/kit`:** `Reactive` (`state()`/`derived()`/`effect()` вместо mutableStateOf/LaunchedEffect), `Palette` — токены макета (палитры в `ui/theme/Themes.kt`: spiritus по умолчанию / dynamic / material / `vim:<name>`), `Theme` + `themed{}` (View перекрашивается на месте при смене темы — цвета задавать только через `themed`/`color{}`/`bg{}`), `Dsl` (`vbox`/`hbox`/`text`/`add`, `Type` — типографика, `dp`, `roundRect`/`oval`/`rippleBg`), `Screen` + `Navigator` (стек, анимация, свайп назад на весь экран), `Overlay` (OverlayHost: `Sheet`, `Dialog`, `PopupMenu`, `confirm`/`choose`/`prompt`, `textField`, `button`, `emptyState`, `progress`), `Insets` (`insetsPadding`). Новые общие элементы — в кит, а не копией по экранам.
- Навигация: `ui/Dest.kt` (места назначения, `encode`/`destFromKey` — сохранение стека при пересоздании, #41), `ui/AppScreen.kt` (`AppScreen.dest`, исчерпывающий `screenFor(dest)` — новый Dest = новый экран там же), оболочки `ui/Shell.kt` (телефон: `HomeScreen` с нижней панелью) и `ui/TabletShell.kt` (rail с папками, колонка списка, `showSidePanel` — правая панель, модальные экраны).
- Экраны по пакетам: `ui/home` (вкладки «Настройки»/«Профиль»), `ui/chats` (лента чатов на RecyclerView, свайп папок), `ui/chat` (чат), `ui/settings`, `ui/profile`, `ui/search` (глобальный поиск, пересылка, «Поделиться», поиск в чате), `ui/newchat`, `ui/stickers` (список паков, пак, окно пака, `StickerEditorScreen`, `bindSticker`), `ui/auth` (до входа), `ui/widgets` (аватарка, строки настроек, шапка, обрезка), `ui/AppDialogs.kt` (обновление, сертификат, запрос уведомлений).
- Чат (`ui/chat`): `ChatScreen` — сборка (шапка, лента, поле ввода, отправка); `ChatTimeline` — история, пагинация, SSE/опрос, E2EE, `displayMessages`; `ChatAdapter` + `MessageView` (пузыри, ответ, реакции, пост канала с линией к комментариям) + `MediaViews` (фото-сетка, голосовое, файл, стикер, видео, кружок); `Composer` (поле, кнопки, `RecordButton`, панель голосового) и `RichInput` (системный `EditText` со стилями без маркеров, #243; на сервер — разметка `core/RichMarkdown`); `Recorders` (голосовые и кружки, CameraX) + `VideoNoteOverlay`; `MessageMenu` (полоса реакций со свайпом и полная сетка), `ChatDialogs` (правка, «Просмотры», реакции, уведомления чата); `MessagePanel` (эмодзи/стикеры/GIF), `AttachSheet`/`AttachPreview`, `MediaViewer`, `PhotoEditor`, `CommentsScreen`, `ChatMediaPane` (медиа/файлы/ссылки), `SwipeToReply`. Новое — отдельными View/держателями рядом, не в `ChatScreen`.
- Чистая логика (без UI, с тестами) — `ui/*.kt` верхнего уровня: `Format`, `Timeline` (`mergeTimeline`), `Reactions`, `MessageActions`, `MentionLogic`, `StickerEditorLogic`, `GifCodec`, `EmojiData`, `StickerEmojiIndex` (#169), `Share` (`SharePayload`, `PendingShare`), `Permissions` (`AppPermissions`), `MediaCompress` и т.п.
- Иконки — векторные `res/drawable/ic_*.xml` (генерирует `scripts/gen_android_icons.py`). Снимки экранов в JVM — Robolectric: `bash scripts/harness/gradle.sh testDebugUnitTest -Psnapshots=1` → PNG в `app/build/snapshots` (`app/src/test/.../ui/snapshots`).
- `data/ApiClient.kt` — весь REST, refresh по 401. `data/SseClient.kt` — SSE с бэкоффом. `data/CertMonitor.kt` — TLS: TOFU-пиннинг fail-closed, первое подключение закрепляет отпечаток молча (самоподписанный сертификат штатный, правило 4 в CLAUDE.md; диалог подтверждения #150 откачен в #236).
- `service/SseDaemonService.kt` — foreground-сервис SSE + системные уведомления (`maybeNotify`), `BootReceiver`. `SpiritusApp` — при появлении сети `repo.flush()` очереди исходящих (#261).
- `core/SecretCrypto.kt` — E2EE (X25519 + HKDF + AES-256-GCM). `core/SettingsStore.kt` — DataStore-настройки.
- Строки: `res/values/strings.xml` (en) и `res/values-ru/strings.xml` — **добавлять в оба**; строки нового дизайна — `strings_redesign.xml`.
- Состояния местами строковые (`recState`, `recordMode`, `tab`) — при касании переводить в enum.

## Правила кита (на них уже спотыкались)

- `themed{}`, `color{}`, `tint{}`, `bg{}`, `clickable{}` **накапливают** правила — вызывать только при создании View. В bind строк красить напрямую из `Theme.palette`: смена темы сама перепривязывает `RecyclerView`.
- `themed{}` срабатывает сразу. Не обращаться из него к полю, которое ещё присваивается (`val view = hbox { themed { view… } }` — падение при старте).
- `textView()`/`text()` уже заводят правило цвета — постоянный цвет задавать через `themed { setTextColor(…) }`, иначе смена темы его перекроет.
- Меняя `layoutParams` в bind, присваивать их обратно (`v.layoutParams = lp`), иначе не будет `requestLayout()`.
- `insetsPadding()` запоминает текущие отступы как базовые — `pad()` вызывать до него.
- `StateFlow` не повторяет одинаковое значение: «сигнал» делать счётчиком, а не `Unit`.
- FLAG_SECURE ставит только `App.updateSecure()` по `AppScreen.secure`; в экранах вручную не трогать.
- Лента при сжатии (клавиатура, панели) сама низ не держит — в `ChatScreen` для этого держится признак «у низа».
- Сборка и юнит-тесты по отдельным экранам не ловят падения View при создании (так упал 1.25.0, #271). **`StartupTest`** (Robolectric) запускает приложение целиком — без входа, вошедшим на телефоне и планшете — и открывает каждый `Dest`: новый `Dest` добавлять в его список. Перед релизом всё равно запускать на устройстве или эмуляторе.

## Известные грабли (Android)

- Android-эвристика «уведомления старше старта стрима − 30 с не показывать» в `SseDaemonService` оставлена как страховка.
- Новые строки Android — в отдельный `strings_<фича>.xml` (см. `strings_realtime.xml`).
- Волна голосовых настоящая (с 1.3.0); у старых сообщений без `waveform` рисуется псевдо-волна по id. В SECRET-чатах волна не отправляется.
- `MediaStore`: `LIMIT` в `sortOrder` на Android 11+ запрещён — лимит через `Bundle` (`loadRecentMedia`).
- `decodeSampled` принимает фабрику потока: один `InputStream` нельзя читать дважды (раньше превью больших фото было пустым).
- Uri из буфера обмена/клавиатуры/«Поделиться» сразу копировать в кэш (`MediaCompress.copyToCache`) — права на чтение временные.
- Release собирается с R8 (с 1.5.1). Новые классы, которые достаются рефлексией, — правило в `app/proguard-rules.pro`; `@Serializable` уже покрыты. Проверять `assembleRelease` на эмуляторе, а не только debug. `targetSdk` не поднимать до 35 без #11 — Android 15 гасит `dataSync`-сервис через 6 ч в сутки.
- В `spiritus-android/gradle.properties` нельзя прописывать `org.gradle.java.home` — путь машинно-специфичный и ломает сборку на Windows и в CI.
- `AppUpdater`: имя ассета `spiritus-<versionName>-<versionCode>.apk` — контракт между release.yml и приложением (тест `AppUpdaterNameTest`).
- Чтобы раздать новую версию приложения, поднимать `versionCode` и `versionName` в `app/build.gradle.kts` — иначе релиз не создастся.
- Звонки (libwebrtc): **не вызывать `pc.transceivers`/`receivers`/`senders`** — каждый вызов делает `dispose()` обёрткам прошлого вызова вместе с треками (видео собеседника гасло, #604). Удалённые треки — из `Observer.onTrack`; их обёртки не dispose'ить вручную (освобождает `pc.dispose()`).
