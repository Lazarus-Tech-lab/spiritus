@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.cache.OutboxCodec
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.core.cache.PendingAttachment
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SendOutcome
import ru.spiritus.android.data.SendSpec
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.core.ChatScrollStore
import ru.spiritus.android.core.ScrollAnchor
import ru.spiritus.android.core.MAX_MESSAGE_LENGTH
import ru.spiritus.android.core.splitMessage
import ru.spiritus.android.core.MessageQuote
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.ui.components.AvatarCircle
import ru.spiritus.android.ui.components.ConfirmDialog
import ru.spiritus.android.ui.components.apiErrorText
import ru.spiritus.android.ui.components.formatDateOnly
import ru.spiritus.android.ui.components.formatDuration
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.presenceLabel
import ru.spiritus.android.ui.components.rememberLocale
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.text.input.placeCursorAtEnd

// #31: FailedSend/PendingSend убраны — статусы «отправляется/ошибка» теперь живут в очереди
// исходящих (Room, таблица outbox) и переживают пересоздание экрана и перезапуск приложения.

// ---------------- Chat screen ----------------

internal fun dayKeyOf(iso: String?): LocalDate? =
    ru.spiritus.android.ui.components.parseInstant(iso)?.atZone(ZoneId.systemDefault())?.toLocalDate()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    vm: MainViewModel,
    chatId: String,
    highlightMessageId: String? = null,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenComments: (postId: String, preview: String?) -> Unit,
    onOpenUser: (String) -> Unit,
    onSearchInChat: () -> Unit,
    /** #157: тап по #тегу открывает поиск по чату с этим запросом. */
    onSearchQuery: (String) -> Unit = {},
    onForward: (messageIds: List<String>) -> Unit,
    onOpenStickerPack: (String) -> Unit = {},
    initialShare: SharePayload? = null,
    onShareConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val typingStrings = remember(context) {
        val res = context.resources
        TypingStrings(
            plain = res.getString(R.string.chat_typing),
            named = { name -> res.getString(R.string.chat_typing_named, name) },
            pair = { a, b -> res.getString(R.string.chat_typing_two, a, b) },
            more = { name, n -> res.getQuantityString(R.plurals.chat_typing_and_more, n, name, n) },
            someone = res.getString(R.string.chat_typing_someone),
        )
    }
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id
    val sseState by SseHub.connectionState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    // История, пагинация, SSE и секретная сессия — ChatTimeline.kt.
    val timeline = rememberChatTimeline(vm, chatId)

    // #69: в SECRET-чате запрещаем скриншоты/запись экрана и скрываем превью в «Недавних».
    SecureWindowEffect(timeline.isSecretChat)

    var highlightedMessageId by remember(chatId) { mutableStateOf<String?>(null) }
    /** Ответ на сообщение (#8): что цитируем в следующей отправке. */
    var replyTo by remember(chatId) { mutableStateOf<MessageResponse?>(null) }
    /**
     * Реакция (#9): тот же эмодзи — снять, другой — поставить. Сразу меняем ленту (оптимистично),
     * потом подменяем ответом сервера; ошибка — откат и снэкбар.
     */
    fun react(msg: MessageResponse, emoji: String) {
        val target = msg.reactionAfterPick(emoji)
        val before = timeline.messages.firstOrNull { it.id == msg.id } ?: return
        timeline.messages = timeline.messages.map { if (it.id == msg.id) it.withMyReaction(target) else it }
        scope.launch {
            try {
                val fresh = if (target == null) vm.api.removeReaction(chatId, msg.id)
                    else vm.api.setReaction(chatId, msg.id, target)
                timeline.messages = timeline.messages.map { if (it.id == msg.id) fresh else it }
            } catch (e: Exception) {
                timeline.messages = timeline.messages.map { if (it.id == msg.id) before else it }
                snackbar.showSnackbar(apiErrorText(context, e))
                return@launch
            }
            // #77: недавние реакции первыми в быстром ряду; снятие не запоминаем. Вне try — сбой DataStore не откатывает реакцию.
            if (target != null) runCatching { vm.settings.pushReactionRecent(target) }
        }
    }
    /** Прокрутка к сообщению по тапу на цитату. */
    var jumpTo by remember(chatId) { mutableStateOf<String?>(null) }
    var receiptsFor by remember { mutableStateOf<MessageResponse?>(null) }

    // #243: поле ввода на EditText — видимый текст в textState.text, на сервер — textState.markdown().
    val textState = remember(chatId) { RichComposerState() }
    var panelOpen by remember { mutableStateOf(false) }
    var headerMenuOpen by remember { mutableStateOf(false) }
    var compressImages by remember { mutableStateOf(true) }
    val keyboardController = LocalSoftwareKeyboardController.current
    var pendingUris by remember(chatId) { mutableStateOf<List<Uri>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
    /** Отправка текста в Composer: пока идёт чужая загрузка файла, текст можно отправлять. */
    var textSending by remember { mutableStateOf(false) }
    var attachMenuOpen by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var previewUris by remember { mutableStateOf<List<Uri>?>(null) }
    var previewIndex by remember { mutableStateOf(0) }
    var previewCaption by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }

    /** Предпросмотр вложений с переносом набранного текста поля ввода в подпись (#74). */
    fun openPreviewFromInput(uris: List<Uri>) {
        previewUris = uris
        previewIndex = 0
        previewCaption = androidx.compose.ui.text.input.TextFieldValue(
            previewCaptionFromInput(textState.markdown())
        )
    }

    var editingFor by remember { mutableStateOf<MessageResponse?>(null) }
    var deleteFor by remember { mutableStateOf<MessageResponse?>(null) }
    // #7/#85: настройки уведомлений чата и подтверждение очистки истории.
    var notificationsOpen by remember { mutableStateOf(false) }
    var clearHistoryConfirm by remember { mutableStateOf(false) }
    // #72: выход из группы/канала и удаление чата.
    var leaveChatConfirm by remember { mutableStateOf(false) }
    var deleteChatConfirm by remember { mutableStateOf(false) }
    // Мультивыбор (#10): непустое множество = режим выбора; тап по пузырю переключает.
    var selectedIds by remember(chatId) { mutableStateOf<Set<String>>(emptySet()) }
    // #155: id сообщения, в котором сейчас выделяется текст (SelectionContainer).
    var textSelectId by remember(chatId) { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedIds) { if (selectedIds.isEmpty()) textSelectId = null }
    var deleteSelectionConfirm by remember { mutableStateOf(false) }
    val selectionMode = selectedIds.isNotEmpty()
    // #206: пересчёт только при изменении ленты/выбора, а не на каждую рекомпозицию экрана.
    val selectedMessages by remember(timeline) {
        androidx.compose.runtime.derivedStateOf { timeline.displayMessages.filter { it.id in selectedIds } }
    }
    val deletableSelected by remember(timeline, selfId) {
        androidx.compose.runtime.derivedStateOf { selectedMessages.filter { it.senderId == selfId && !it.deleted } }
    }
    // Кто поставил реакцию (#59): сообщение + выбранный эмодзи (null — вкладка «Все»).
    var reactionUsersFor by remember { mutableStateOf<Pair<MessageResponse, String?>?>(null) }
    var previewImage by remember { mutableStateOf<AttachmentResponse?>(null) }
    // Тап на стикер в чате: окно стикерпака поверх чата. Навигацию не открываем —
    // иначе ChatScreen выходит из композиции и играющий фоновый плеер останавливается.
    var stickerPackSheetId by remember(chatId) { mutableStateOf<String?>(null) }
    var showVideoRecorder by remember { mutableStateOf(false) }
    // #31: очередь исходящих чата — «отправляется»/«Не отправлено» берутся из outbox (Room),
    // версия в репозитории оповещает о любом изменении (после отправки, ретрая, удаления).
    var outboxRows by remember(chatId) { mutableStateOf<List<OutboxEntry>>(emptyList()) }
    val outboxVersion by vm.repo.outboxVersion.collectAsState()
    val outboxProgress by vm.repo.uploadProgress.collectAsState()
    LaunchedEffect(chatId, outboxVersion) { outboxRows = vm.repo.outboxForChat(chatId) }
    var autoPlayVoiceId by remember { mutableStateOf<String?>(null) }
    // Последний запуск записи упёрся в запрос разрешения: короткий тап не должен менять режим.
    var lastStartAskedPermission by remember { mutableStateOf(false) }

    // Запись голосовых и кружков — ChatRecorders.kt; здесь разрешения, жесты кнопки и отправка.
    val voice = rememberVoiceRecorder(snackbar)
    val video = rememberVideoNoteRecorder(snackbar)
    var holdCancelled by remember { mutableStateOf(false) }
    var holdLockedZone by remember { mutableStateOf(false) }
    var confirmDiscardVoice by remember { mutableStateOf(false) }
    val recordMode by vm.recordMode.collectAsState()
    val reactionRecents by vm.settings.reactionRecents.collectAsState(initial = emptyList())

    val requestCameraForVideo = rememberPermissionRequest(
        permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
        deniedText = R.string.perm_camera_denied,
        isGranted = { AppPermissions.has(it, Manifest.permission.CAMERA) }
    ) { granted ->
        video.cameraGranted = granted
        if (granted) scope.launch { snackbar.showSnackbar(context.getString(R.string.record_hold_video_hint)) }
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /** Результат очереди: Sent — в ленту, Queued — снэкбар «отправится позже», Failed — снэкбар. */
    fun applySendOutcome(outcome: SendOutcome) {
        when (outcome) {
            is SendOutcome.Sent -> {
                timeline.messages = timeline.messages + outcome.message
                replyTo = null
                timeline.markReadUpTo(outcome.message.createdAt)
            }
            SendOutcome.Queued -> {
                replyTo = null
                scope.launch { snackbar.showSnackbar(context.getString(R.string.offline_queued)) }
            }
            is SendOutcome.Failed -> scope.launch { snackbar.showSnackbar(apiErrorText(context, outcome.error)) }
        }
    }

    suspend fun uploadAndSendVideo(file: File, durationSec: Int): Boolean {
        // #31: кружок уходит через очередь — шифруем при постановке, грузит воркер/flush.
        val outcome = vm.repo.enqueue(SendSpec(
            chatId = chatId,
            attachments = listOf(PendingAttachment(
                uri = file.absolutePath,
                fileName = file.name,
                contentType = "video/mp4",
                kind = "VIDEO_MESSAGE",
                durationSec = durationSec.coerceIn(1, 180)
            )),
            replyToMessageId = replyTo?.id,
            secretKey = if (timeline.chat?.type == "SECRET") timeline.secretKey else null,
            compress = false
        ))
        applySendOutcome(outcome)
        return outcome !is SendOutcome.Failed
    }

    fun startVideoHold(): Boolean {
        if (!video.cameraGranted) {
            lastStartAskedPermission = true
            requestCameraForVideo()
            return false
        }
        lastStartAskedPermission = false
        panelOpen = false
        keyboardController?.hide()
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        return video.startHold()
    }

    fun onVideoHoldEnd(cancelled: Boolean, lockedZone: Boolean, heldMs: Long) {
        if (video.state != "holding" && video.state != "locked") return
        if (heldMs < 250 && video.sec < 1) {
            video.discard()
            vm.setRecordMode("voice")
            scope.launch { snackbar.showSnackbar(context.getString(R.string.record_hold_voice_hint)) }
            return
        }
        when {
            cancelled -> video.discard()
            video.state == "holding" && lockedZone -> video.state = "locked"
            video.state == "holding" -> {
                if (video.sec >= 1) video.finishSend()
                else {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.record_too_short)) }
                    video.discard()
                }
            }
        }
    }

    val requestMic = rememberPermissionRequest(
        permissions = arrayOf(Manifest.permission.RECORD_AUDIO),
        deniedText = R.string.perm_mic_denied
    ) { granted ->
        if (granted) scope.launch { snackbar.showSnackbar(context.getString(R.string.record_hold_voice_hint)) }
    }

    fun startVoiceRecording(): Boolean {
        if (!hasMicPermission()) {
            lastStartAskedPermission = true
            requestMic()
            return false
        }
        lastStartAskedPermission = false
        // #42: новая запись гасит плееры и авто-воспроизведение предыдущего голосового.
        autoPlayVoiceId = null
        VoicePlayback.stopAll()
        val ok = voice.start()
        if (ok) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        return ok
    }

    suspend fun uploadAndSendVoice(file: File, durationSec: Int, levels: List<Float>): Boolean {
        // #31: голосовое уходит через очередь: сжатие/шифрование при постановке, грузит flush.
        val outcome = vm.repo.enqueue(SendSpec(
            chatId = chatId,
            attachments = listOf(PendingAttachment(
                uri = file.absolutePath,
                fileName = file.name,
                contentType = "audio/mp4",
                kind = "VOICE",
                durationSec = durationSec.coerceAtLeast(1),
                waveform = WaveformCodec.encode(levels)
            )),
            replyToMessageId = replyTo?.id,
            secretKey = if (timeline.chat?.type == "SECRET") timeline.secretKey else null,
            compress = false
        ))
        applySendOutcome(outcome)
        return outcome !is SendOutcome.Failed
    }

    voice.onSend = { f, d, lv -> uploadAndSendVoice(f, d, lv) }
    voice.setSending = { sending = it }
    video.onSend = { f, d -> uploadAndSendVideo(f, d) }
    video.setSending = { sending = it }

    fun onRecordHoldEnd(cancelled: Boolean, lockedZone: Boolean, heldMs: Long) {
        if (voice.state != "holding" && voice.state != "locked") return
        if (heldMs < 250 && voice.sec < 1) {
            // Short tap on the record button: toggle voice/video mode (spec 11.1).
            voice.discard()
            val newMode = if (recordMode == "voice") "video" else "voice"
            vm.setRecordMode(newMode)
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            scope.launch {
                snackbar.showSnackbar(
                    context.getString(
                        if (newMode == "voice") R.string.record_hold_voice_hint else R.string.record_hold_video_hint
                    )
                )
            }
            return
        }
        when {
            cancelled -> voice.discard()
            voice.state == "holding" && lockedZone -> voice.state = "locked"
            voice.state == "holding" -> {
                if (voice.sec >= 1) {
                    voice.finishSend()
                } else {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.record_too_short)) }
                    voice.discard()
                }
            }
            // locked: releasing the finger keeps recording hands-free
        }
    }

    LaunchedEffect(holdLockedZone) {
        if (holdLockedZone) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }


    androidx.activity.compose.BackHandler(enabled = panelOpen) {
        panelOpen = false
    }
    androidx.activity.compose.BackHandler(enabled = voice.state == "locked" || voice.state == "preview") {
        voice.discard()
    }
    androidx.activity.compose.BackHandler(enabled = video.state == "holding" || video.state == "locked") {
        video.discard()
    }
    androidx.activity.compose.BackHandler(enabled = selectionMode) {
        selectedIds = emptySet()
    }

    val listState = rememberLazyListState()

    // Видимость клавиатуры (#71): при открытии/закрытии IME приходят инсеты, поэтому
    // recomposition читает актуальное значение. Используется для автоскролла к
    // последнему сообщению и закрытия панели эмодзи при тапе в поле ввода.
    // Ключ для скролла — сам imeBottom (не boolean): IME открывается анимацией, и при
    // переходе false->true высота ещё почти полная — скролл «слишком рано», а затем
    // вьюпорт продолжает сжиматься и последнее сообщение снова уходит под клавиатуру.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    val isImeVisible = imeBottom > 0

    val dayKeys = remember(timeline.displayMessages) { timeline.displayMessages.map { dayKeyOf(it.createdAt) } }
    val sendingRows = remember(outboxRows) { outboxRows.filter { it.status != OutboxEntry.STATUS_ERROR } }
    val failedRows = remember(outboxRows) { outboxRows.filter { it.status == OutboxEntry.STATUS_ERROR } }

    val voiceOrder = remember(timeline.displayMessages) {
        timeline.displayMessages.flatMap { m -> m.attachments.filter { it.isAudio }.map { it.id } }
    }

    fun loadOlder() = timeline.loadOlder(listState)

    // Jump-to-message (from in-timeline.chat search): load older pages until found.
    LaunchedEffect(highlightMessageId, jumpTo, timeline.loading) {
        val target = jumpTo ?: highlightMessageId ?: return@LaunchedEffect
        if (timeline.loading) return@LaunchedEffect
        var attempts = 0
        while (attempts < 10) {
            val idx = timeline.displayMessages.indexOfFirst { it.id == target }
            if (idx >= 0) {
                highlightedMessageId = target
                listState.scrollToItem(idx)
                delay(3500)
                highlightedMessageId = null
                break
            }
            if (timeline.reachedStart) break
            attempts++
            loadOlder()
            delay(700)
        }
        jumpTo = null
    }

    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex
        }.collect { idx ->
            if (idx <= 1 && timeline.messages.isNotEmpty()) loadOlder()
        }
    }

    // Прокрутка вниз при первой загрузке и при новых сообщениях. Ключ — id последнего
    // сообщения, а не размер: подгрузка старых сверху не должна уводить к концу (#98).
    var lastMessageId by remember { mutableStateOf<String?>(null) }
    val savedAnchor = remember(chatId) { ChatScrollStore.load(context, chatId) }
    var positionRestored by remember(chatId) { mutableStateOf(false) }
    LaunchedEffect(timeline.displayMessages.lastOrNull()?.id) {
        val last = timeline.displayMessages.lastOrNull() ?: return@LaunchedEffect
        if (last.id == lastMessageId) return@LaunchedEffect
        val firstLoad = lastMessageId == null
        lastMessageId = last.id
        val nearBottom = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            ?.let { it >= timeline.displayMessages.lastIndex - 2 } ?: true
        val ownLast = last.senderId == selfId
        if (firstLoad) {
            // #152: возвращаем позицию, на которой пользователь вышел из чата (или открыл «Инфо»).
            val restoreIdx = savedAnchor?.let { a ->
                timeline.displayMessages.indexOfFirst { it.id == a.messageId }.takeIf { it >= 0 }
            }
            if (restoreIdx != null) {
                listState.scrollToItem(restoreIdx, savedAnchor!!.offset)
            } else {
                listState.scrollToItem(timeline.displayMessages.lastIndex)
            }
            positionRestored = true
        } else if (ownLast || nearBottom) {
            listState.scrollToItem(timeline.displayMessages.lastIndex)
        }
    }

    // #152: запоминаем позицию ленты. У самого низа позицию не храним — чат откроется внизу.
    LaunchedEffect(listState, chatId) {
        // Пишем не на каждый кадр прокрутки, а когда лента остановилась (collectLatest + пауза).
        androidx.compose.runtime.snapshotFlow {
            Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, listState.canScrollForward)
        }.collectLatest { (idx, offset, canScrollForward) ->
            if (!positionRestored) return@collectLatest
            delay(400)
            val anchorId = timeline.displayMessages.getOrNull(idx)?.id
            ChatScrollStore.save(
                context, chatId,
                if (canScrollForward && anchorId != null) ScrollAnchor(anchorId, offset) else null
            )
        }
    }

    // #71: при открытии клавиатуры вьюпорт LazyColumn сжимается, но позиция скролла
    // сохраняется — последние сообщения уходят под клавиатуру.
    // Детектим появление клавиатуры через сжатие вьюпорта (надежнее WindowInsets.ime,
    // который может быть 0 при adjustResize в манифесте).
    // Используем snapshotFlowcontinuous collection + LaunchedEffect с ключом viewportHeight,
    // эффект перезапускается при изменении высоты, и каждый раз проверяем/скроллим.
    // #71: при открытии клавиатуры вьюпортLazyColumn сжимается, но позиция скролла
    // сохраняется — последние сообщения уходят под клавиатуру.
    // Детектим появление клавиатуры через сжатие вьюпорта (надежнее WindowInsets.ime,
    // который может быть 0 при adjustResize в манифесте).
    // LaunchedEffect получает новый ключ при изменении viewportSize.height — перезапускается
    // каждый раз, когда система сжимает окно под клавиатуру.
    // #151/#211/#232: прокрутка при открытии клавиатуры и рост поля ввода — раздельно.
    // Клавиатуру ловим по высоте всего содержимого экрана под imePadding (лента + низ): её меняет
    // только IME, а рост поля ввода, счётчик и панель ответа лишь перераспределяют место внутри.
    // Сжалось на ≥ 120 dp против максимума → клавиатура открылась → к последнему (если включено).
    val scrollOnKeyboard by vm.settings.scrollOnKeyboard.collectAsState(initial = true)
    var contentHeight by remember { mutableIntStateOf(0) }
    var fullContentHeight by remember { mutableIntStateOf(0) }
    var lastContentHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(contentHeight) {
        val h = contentHeight
        if (h <= 0) return@LaunchedEffect
        val shrinking = lastContentHeight > 0 && h < lastContentHeight
        lastContentHeight = h
        if (h >= fullContentHeight) {
            fullContentHeight = h
            return@LaunchedEffect
        }
        val keyboardShrinkPx = 120f * context.resources.displayMetrics.density
        if (scrollOnKeyboard && shrinking && !selectionMode && timeline.displayMessages.isNotEmpty() &&
            fullContentHeight - h >= keyboardShrinkPx
        ) {
            listState.scrollToItem(timeline.displayMessages.lastIndex)
        }
    }
    // Рост поля ввода (и прочего низа) при той же высоте экрана: позицию не сбрасываем. Был у самого
    // низа — сдвигаем ленту ровно на прирост, чтобы последнее сообщение не ушло под поле; листал
    // историю — ничего не делаем (LazyColumn держит верх, позиция не меняется).
    var wasAtBottom by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        // Обновляется только от прокрутки (индекс/смещение), а не от смены высоты ленты.
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { wasAtBottom = !listState.canScrollForward }
    }
    var lastViewport by remember { mutableIntStateOf(0) }
    var lastViewportContent by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState.layoutInfo.viewportSize.height) {
        val v = listState.layoutInfo.viewportSize.height
        if (v <= 0) return@LaunchedEffect
        val delta = lastViewport - v
        val sameScreen = lastViewportContent == contentHeight
        lastViewport = v
        lastViewportContent = contentHeight
        if (delta > 0 && sameScreen && wasAtBottom && !selectionMode) {
            listState.scrollBy(delta.toFloat())
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) openPreviewFromInput(uris)
    }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) openPreviewFromInput(uris)
    }
    // Камера — первая ячейка галереи вложений: снимок в cache/camera через FileProvider.
    var cameraShotUri by remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val shot = cameraShotUri
        if (ok && shot != null) openPreviewFromInput(listOf(shot))
    }
    fun launchCamera() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", File(dir, "photo_${System.currentTimeMillis()}.jpg")
        )
        cameraShotUri = uri
        runCatching { takePictureLauncher.launch(uri) }
    }
    val requestCameraForPhoto = rememberPermissionRequest(
        permissions = arrayOf(Manifest.permission.CAMERA),
        deniedText = R.string.perm_camera_denied
    ) { granted ->
        video.cameraGranted = granted
        if (granted) launchCamera()
    }

    /** Картинки из буфера/клавиатуры/«Поделиться»: копия в кэш → превью с подписью. */
    fun openPreviewFor(received: List<Uri>, caption: String = "") {
        val copied = received.mapNotNull { MediaCompress.copyToCache(context, it) }
        if (copied.isEmpty()) {
            scope.launch { snackbar.showSnackbar(context.getString(R.string.attach_paste_failed)) }
            return
        }
        previewUris = copied
        previewIndex = 0
        previewCaption = androidx.compose.ui.text.input.TextFieldValue(caption)
    }

    LaunchedEffect(initialShare) {
        val share = initialShare ?: return@LaunchedEffect
        if (share.uris.isNotEmpty()) {
            previewUris = share.uris
            previewIndex = 0
            previewCaption = androidx.compose.ui.text.input.TextFieldValue(share.text ?: "")
        } else if (!share.text.isNullOrBlank()) {
            textState.setTextAndPlaceCursorAtEnd(share.text)
        }
        onShareConsumed()
    }

    /**
     * Ставит сообщение в очередь исходящих (#31): сжатие и шифрование (SECRET) — при постановке,
     * отправка — сразу же, а при отсутствии сети WorkManager'ом при появлении связи.
     * false — только при ошибке сервера/подготовки (строка тогда видна в ленте как «Не отправлено»).
     */
    suspend fun sendNow(bodyText: String, rawUris: List<Uri>, compress: Boolean = true, asFiles: Boolean = false): Boolean {
        val secret = timeline.chat?.type == "SECRET"
        val key = timeline.secretKey
        if (secret && key == null) {
            snackbar.showSnackbar(context.getString(R.string.secret_wait_peer))
            return false
        }
        val outcome = vm.repo.enqueue(SendSpec(
            chatId = chatId,
            body = bodyText.ifEmpty { null },
            attachments = rawUris.map { PendingAttachment(uri = it.toString(), fileName = "", contentType = "") },
            replyToMessageId = replyTo?.id,
            secretKey = if (secret) key else null,
            compress = compress,
            asFiles = asFiles
        ))
        applySendOutcome(outcome)
        return outcome !is SendOutcome.Failed
    }

    /** Тело строки очереди для показа: SECRET-шифротекст расшифровываем своим ключом. */
    fun outboxBody(row: OutboxEntry): String? {
        val body = row.body ?: return null
        if (row.nonce == null) return body
        val key = timeline.secretKey ?: return body
        return SecretCrypto.decryptText(key, row.nonce, body) ?: body
    }

    /** Синтетическое сообщение для пузыря очереди (серверных полей у строки ещё нет). */
    fun outboxMessage(row: OutboxEntry): MessageResponse = MessageResponse(
        id = row.id,
        chatId = chatId,
        senderId = selfId ?: "",
        body = outboxBody(row),
        stickerId = row.stickerId,
        createdAt = java.time.Instant.ofEpochMilli(row.createdAt).toString(),
        attachments = emptyList()
    )

    /** Пузырь строки очереди (#31): превью вложений с прогрессом либо текст/стикер + статус. */
    @Composable
    fun OutboxRowBubble(row: OutboxEntry, sending: Boolean) {
        val attachments = remember(row.attachments) {
            runCatching { OutboxCodec.decode(row.attachments) }.getOrDefault(emptyList())
        }
        val first = attachments.firstOrNull()
        // Превью: у шифрованного файла остаётся незашифрованная копия (previewUri), иначе — текст.
        val preview = first?.let { att ->
            val raw = att.previewUri ?: att.uri.takeIf { !att.encrypted }
            when {
                raw == null -> null
                raw.contains("://") -> Uri.parse(raw)
                else -> java.io.File(raw).let(Uri::fromFile)
            }
        }
        val isImage = first?.contentType?.startsWith("image/") == true
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            if (first != null && !isImage && first.kind == null) {
                // #166: документы/видео — не картинка: строка с именем, прогрессом и отменой.
                PendingFileBubble(
                    name = if (attachments.size > 1) "${first.fileName} +${attachments.size - 1}" else first.fileName,
                    progress = outboxProgress[row.id],
                    onCancel = { scope.launch { vm.repo.deleteEntry(row.id) } }
                )
            } else if (preview != null && isImage) {
                PendingImageBubble(
                    uri = preview,
                    progress = outboxProgress[row.id],
                    onCancel = { scope.launch { vm.repo.deleteEntry(row.id) } }
                )
            } else {
                MessageBubble(
                    vm = vm,
                    message = outboxMessage(row),
                    chat = timeline.chat,
                    selfId = selfId,
                    onLongClick = { },
                    onImageClick = { },
                    onComments = { }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (sending) {
                    Text(
                        stringResource(R.string.offline_sending),
                        style = MaterialTheme.typography.labelMedium
                    )
                    TextButton(onClick = { scope.launch { vm.repo.deleteEntry(row.id) } }) {
                        Text(stringResource(R.string.common_cancel))
                    }
                } else {
                    Text(
                        stringResource(R.string.failed_not_sent),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium
                    )
                    TextButton(onClick = {
                        scope.launch { applySendOutcome(vm.repo.retryEntry(row.id)) }
                    }) { Text(stringResource(R.string.common_retry)) }
                    TextButton(onClick = { scope.launch { vm.repo.deleteEntry(row.id) } }) {
                        Text(stringResource(R.string.common_delete))
                    }
                }
            }
        }
    }

    fun sendText() {
        val body = textState.markdown().trim()
        if ((body.isEmpty() && pendingUris.isEmpty()) || textSending) return
        textSending = true
        val toSend = pendingUris
        scope.launch {
            try {
                // #156: длинный текст делим на части; вложения уходят с первой.
                val parts = splitMessage(body).ifEmpty { listOf("") }
                var ok = true
                for ((i, part) in parts.withIndex()) {
                    ok = sendNow(part, if (i == 0) toSend else emptyList())
                    if (!ok) break
                }
                if (ok) {
                    textState.clearText()
                    pendingUris = emptyList()
                }
                // Ошибка — строка уже лежит в очереди со статусом error: ретрай из ленты.
            } finally {
                textSending = false
            }
        }
    }



    // Отправка стикера по id: из панели стикеров и из окна пака по тапу (#170).
    fun sendStickerById(stickerId: String) {
        sending = true
        scope.launch {
            try {
                val outcome = vm.repo.enqueue(SendSpec(
                    chatId = chatId,
                    stickerId = stickerId,
                    replyToMessageId = replyTo?.id
                ))
                applySendOutcome(outcome)
            } finally {
                sending = false
            }
        }
    }

    val chatInfo = timeline.chat
    val other = chatInfo?.otherParticipant(selfId)
    val title = when (chatInfo?.type) {
        "SELF" -> stringResource(R.string.chat_saved_messages)
        else -> chatInfo?.displayTitle(selfId) ?: ""
    }
    val subtitle = when (chatInfo?.type) {
        "DIRECT" -> other?.let { presenceLabel(it.online, it.lastSeenAt) } ?: ""
        "GROUP" -> stringResource(R.string.chat_group_members, chatInfo.participants.size)
        "CHANNEL" -> stringResource(R.string.chat_channel_subscribers)
        else -> ""
    }
    // «Печатает…» вместо статуса (#4, #60): в личке — просто «печатает…», в группе — с именами
    // (см. ChatTyping.kt); неизвестного участника перечитываем chatInfo один раз.
    val typingIds = timeline.typingUserIds
    val typingKey = remember(typingIds) { typingIds.toSet() }
    LaunchedEffect(chatId, typingKey) {
        val participants = chatInfo?.participants
        if (participants != null && typingKey.isNotEmpty() && typingKey.any { id -> participants.none { it.userId == id } }) {
            timeline.refreshChatInfo()
        }
    }
    val typingText = typingLabel(
        typingNames(typingIds, chatInfo?.participants),
        chatInfo?.type == "DIRECT" || chatInfo?.type == "SECRET",
        typingStrings,
    )
    val canPost = chatInfo?.canPost ?: true
    // Своё «печатает…»: не чаще раза в 4 с, пока меняется текст; в «Избранном» и без права писать — нет.
    LaunchedEffect(chatId, canPost, chatInfo?.type) {
        if (!canPost || chatInfo == null || chatInfo.type == "SELF") return@LaunchedEffect
        var lastSent = 0L
        var initial = true
        androidx.compose.runtime.snapshotFlow { textState.text.toString() }.collect { text ->
            if (initial) { initial = false; return@collect }
            val now = System.currentTimeMillis()
            if (text.isNotBlank() && now - lastSent >= 4_000) {
                lastSent = now
                vm.api.sendTyping(chatId)
            }
        }
    }
    // Шапка как в Telegram (ROADMAP 2.6): тап → профиль собеседника / инфо группы или канала.
    val openHeader: (() -> Unit)? = when (chatInfo?.type) {
        "DIRECT", "SECRET" -> other?.let { o -> { onOpenUser(o.userId) } }
        "GROUP", "CHANNEL" -> onOpenInfo
        else -> null
    }
    // Первая встреча с кнопкой записи: объясняем тап/удержание (ROADMAP 2.2).
    LaunchedEffect(canPost, chatInfo != null) {
        if (!canPost || chatInfo == null) return@LaunchedEffect
        val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("record_hint_shown", false)) {
            prefs.edit().putBoolean("record_hint_shown", true).apply()
            delay(800)
            snackbar.showSnackbar(context.getString(R.string.record_first_hint))
        }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            if (selectionMode) {
                SelectionTopBar(
                    count = selectedIds.size,
                    canForward = chatInfo?.type != "SECRET",
                    canDelete = deletableSelected.isNotEmpty(),
                    onClose = { selectedIds = emptySet() },
                    onForward = {
                        val forwardable = selectedMessages.filter { !it.deleted && it.nonce == null }
                        if (forwardable.isEmpty()) {
                            scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_forward_unavailable)) }
                        } else {
                            selectedIds = emptySet()
                            onForward(forwardable.map { it.id })
                        }
                    },
                    onDelete = { deleteSelectionConfirm = true }
                )
            } else TopAppBar(
                title = {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = openHeader != null) { openHeader?.invoke() },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (chatInfo != null) {
                            Box(Modifier.padding(end = 10.dp)) {
                                when (chatInfo.type) {
                                    "DIRECT" -> AvatarCircle(
                                        displayName = other?.displayName ?: title,
                                        avatarUrl = other?.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                        size = 40.dp, authenticated = false,
                                        version = other?.updatedAt
                                    )
                                    else -> AvatarCircle(
                                        displayName = title,
                                        // #82: аватарка GROUP/CHANNEL в шапке.
                                        avatarUrl = chatInfo.avatarUrl?.let { vm.api.absoluteUrl(it) },
                                        size = 40.dp, authenticated = false,
                                        version = chatInfo.updatedAt
                                    )
                                }
                            }
                            Column {
                                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (typingText != null || subtitle.isNotBlank()) {
                                    Text(
                                        typingText ?: subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        color = if (typingText != null || (chatInfo.type == "DIRECT" && other?.online == true))
                                            MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { headerMenuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.chat_menu))
                        }
                        DropdownMenu(expanded = headerMenuOpen, onDismissRequest = { headerMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_search_hint)) },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                onClick = { headerMenuOpen = false; onSearchInChat() }
                            )
                            if (openHeader != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (chatInfo?.type == "DIRECT" || chatInfo?.type == "SECRET") R.string.chat_menu_profile
                                                else R.string.chat_info
                                            )
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                                    onClick = { headerMenuOpen = false; openHeader() }
                                )
                            }
                            // #7: закрепить/открепить чат.
                            DropdownMenuItem(
                                text = { Text(stringResource(if (chatInfo?.isPinned == true) R.string.chat_unpin else R.string.chat_pin)) },
                                leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                                onClick = {
                                    headerMenuOpen = false
                                    scope.launch {
                                        runCatching {
                                            if (chatInfo?.isPinned == true) vm.api.unpinChat(chatId) else vm.api.pinChat(chatId)
                                        }.onSuccess { timeline.chat = it }
                                            .onFailure { snackbar.showSnackbar(apiErrorText(context, it)) }
                                    }
                                }
                            )
                            // #85: уведомления этого чата.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_notifications)) },
                                leadingIcon = {
                                    Icon(
                                        if (chatInfo?.isMuted() == true) Icons.Filled.NotificationsOff else Icons.Filled.Notifications,
                                        contentDescription = null
                                    )
                                },
                                onClick = { headerMenuOpen = false; notificationsOpen = true }
                            )
                            // #7: очистить историю.
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_clear_history)) },
                                leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                                onClick = { headerMenuOpen = false; clearHistoryConfirm = true }
                            )
                            // #72: выход из группы/канала или удаление чата владельцем.
                            if (chatInfo?.type == "GROUP" || chatInfo?.type == "CHANNEL") {
                                if (chatInfo?.role == "OWNER") {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.chat_delete_chat)) },
                                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                        onClick = { headerMenuOpen = false; deleteChatConfirm = true }
                                    )
                                } else {
                                    DropdownMenuItem(
                                        text = {
                                            Text(stringResource(
                                                if (chatInfo?.type == "CHANNEL") R.string.chat_leave_channel else R.string.chat_leave_group
                                            ))
                                        },
                                        leadingIcon = { Icon(Icons.Filled.ExitToApp, contentDescription = null) },
                                        onClick = { headerMenuOpen = false; leaveChatConfirm = true }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding()
                .onSizeChanged { contentHeight = it.height }
        ) {

            // #7: закреплённое сообщение над лентой.
            chatInfo?.pinnedMessage?.let { pinned ->
                PinnedMessageBar(
                    message = pinned,
                    onClick = { jumpTo = pinned.id },
                    onUnpin = {
                        scope.launch {
                            runCatching { vm.api.unpinMessage(chatId) }
                                .onFailure { snackbar.showSnackbar(apiErrorText(context, it)) }
                            timeline.refreshChatInfo()
                        }
                    }
                )
            }

            Box(Modifier.weight(1f)) {
                when {
                    timeline.loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    timeline.errorText != null && timeline.messages.isEmpty() -> {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(timeline.errorText!!, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { timeline.retry() }) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                    }
                    timeline.displayMessages.isEmpty() -> {
                        Column(
                            Modifier.fillMaxSize().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                stringResource(R.string.chat_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            // #44: в «Избранном» и каналах приветствие не предлагаем
                            if (chatInfo?.type != "SELF" && chatInfo?.type != "CHANNEL") {
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = {
                                    textState.setTextAndPlaceCursorAtEnd(context.getString(R.string.greet_text))
                                }) {
                                    Text(stringResource(R.string.chat_greet_button))
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (timeline.loadingOlder) {
                                item(key = "loading_older") {
                                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                            itemsIndexed(
                                timeline.displayMessages,
                                key = { _, m -> m.id },
                                contentType = { _, _ -> "message" }
                            ) { index, message ->
                                // #206: дни посчитаны один раз на ленту, а не дважды на каждый элемент.
                                val prevDay = if (index > 0) dayKeys.getOrNull(index - 1) else null
                                val curDay = dayKeys.getOrNull(index)
                                if (curDay != null && curDay != prevDay) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                formatDateOnly(message.createdAt, locale),
                                                style = MaterialTheme.typography.labelMedium,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                                SwipeToReply(
                                    enabled = canPost && !message.deleted && voice.state == "idle" && !selectionMode,
                                    onReply = { replyTo = message }
                                ) {
                                MessageBubble(
                                    vm = vm,
                                    message = message,
                                    chat = chatInfo,
                                    selfId = selfId,
                                    secretKey = if (timeline.isSecretChat) timeline.secretKey else null,
                                    highlighted = highlightedMessageId == message.id,
                                    selected = message.id in selectedIds,
                                    // #154: тап подсвечивает сообщение и открывает панель действий
                                    // (реакции, ответ, переслать…), как одиночное выделение.
                                    onClick = {
                                        if (selectionMode) selectedIds = selectedIds.toggle(message.id)
                                        else selectedIds = setOf(message.id)
                                    },
                                    textSelectable = message.id == textSelectId,
                                    autoPlayVoiceId = autoPlayVoiceId,
                                    onVoiceFinished = { finishedId ->
                                        val idx = voiceOrder.indexOf(finishedId)
                                        // #42: последнее голосовое не остаётся в режиме автозапуска.
                                        autoPlayVoiceId = if (idx >= 0 && idx < voiceOrder.lastIndex) voiceOrder[idx + 1] else null
                                    },
                                    onVoiceUserPlay = { playedId -> autoPlayVoiceId = playedId },
                                    // Одноразовый автопереход: после старта очищаем, иначе при пролистывании
                                    // к этому сообщению позже оно снова заберёт аудиофокус и поставит фоновую
                                    // музыку на паузу.
                                    onAutoPlayConsumed = { autoPlayVoiceId = null },
                                    onOpenStickerPack = { stickerPackSheetId = it },
                                    onLongClick = {
                                        when {
                                            // #155: повторное долгое нажатие на единственном выбранном
                                            // сообщении включает выделение текста внутри пузыря.
                                            selectedIds == setOf(message.id) && !message.body.isNullOrBlank() ->
                                                textSelectId = message.id
                                            selectionMode -> selectedIds = selectedIds.toggle(message.id)
                                            else -> selectedIds = setOf(message.id)
                                        }
                                    },
                                    onImageClick = { previewImage = it },
                                    onComments = { onOpenComments(message.id, message.body) },
                                    onReplyClick = { jumpTo = it },
                                    onReact = { emoji -> react(message, emoji) },
                                    onShowReactionUsers = { emoji -> reactionUsersFor = message to emoji },
                                    onOpenUser = onOpenUser,
                                    onHashtag = if (!timeline.isSecretChat && (chatInfo?.type == "SELF" || chatInfo?.type == "CHANNEL")) onSearchQuery else null
                                )
                                }
                            }
                            // #31: статусы из очереди исходящих — «отправляется» и «Не отправлено».
                            items(
                                sendingRows,
                                key = { "sending-${it.id}" },
                                contentType = { "outbox" }
                            ) { row ->
                                OutboxRowBubble(row = row, sending = true)
                            }
                            items(
                                failedRows,
                                key = { "failed-${it.id}" },
                                contentType = { "outbox" }
                            ) { row ->
                                OutboxRowBubble(row = row, sending = false)
                            }
                        }
                    }
                }

                // Кнопка «вниз» к последнему сообщению: видна, когда не в конце ленты.
                val showScrollDown by remember {
                    androidx.compose.runtime.derivedStateOf {
                        listState.canScrollForward && timeline.displayMessages.isNotEmpty()
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollDown,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut()
                ) {
                    androidx.compose.material3.SmallFloatingActionButton(
                        onClick = {
                            scope.launch {
                                val total = listState.layoutInfo.totalItemsCount
                                if (total > 0) listState.animateScrollToItem(total - 1)
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.chat_scroll_down)
                        )
                    }
                }
            }

            if (pendingUris.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for ((idx, uri) in pendingUris.withIndex()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    uri.lastPathSegment?.substringAfterLast('/') ?: stringResource(R.string.chat_attachment),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.width(110.dp)
                                )
                                IconButton(
                                    onClick = { pendingUris = pendingUris.filterIndexed { i, _ -> i != idx } },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (selectionMode) {
                selectedMessages.singleOrNull()?.let { msg ->
                    SelectionActionBar(
                        msg = msg,
                        context = MessageActionContext(
                            isOwn = msg.senderId == selfId,
                            chatType = chatInfo?.type,
                            canPost = canPost,
                            pinned = chatInfo?.pinnedMessage?.id == msg.id,
                            singleAttachment = msg.attachments.size == 1
                        ),
                        reactionRecents = reactionRecents,
                        onReact = { emoji ->
                            selectedIds = emptySet()
                            react(msg, emoji)
                        },
                        onAction = { action ->
                            selectedIds = emptySet()
                            when (action) {
                                MessageAction.REPLY -> replyTo = msg
                                MessageAction.QUOTE -> {
                                    // #160: ответ на сообщение + цитата текста в поле ввода.
                                    replyTo = msg
                                    val q = MessageQuote.build(TextStyles.strip(msg.body.orEmpty()))
                                    if (q.isNotEmpty()) textState.appendMarkdown(q)
                                }
                                MessageAction.EDIT -> editingFor = msg
                                MessageAction.COPY -> {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("message", ru.spiritus.android.core.TextStyles.strip(msg.body ?: "")))
                                    scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_copied)) }
                                }
                                MessageAction.PIN -> scope.launch {
                                    try {
                                        if (chatInfo?.pinnedMessage?.id == msg.id) vm.api.unpinMessage(chatId)
                                        else vm.api.pinMessage(chatId, msg.id)
                                        timeline.refreshChatInfo()
                                    } catch (e: Exception) {
                                        snackbar.showSnackbar(apiErrorText(context, e))
                                    }
                                }
                                MessageAction.RECEIPTS -> receiptsFor = msg
                                MessageAction.REACTIONS -> reactionUsersFor = msg to null
                                MessageAction.SAVE_MEDIA -> scope.launch {
                                    var ok = true
                                    for (att in msg.attachments) {
                                        ok = saveAttachmentToDevice(
                                            context, vm, att,
                                            if (timeline.isSecretChat) timeline.secretKey else null
                                        ) && ok
                                    }
                                    android.widget.Toast.makeText(
                                        context,
                                        context.getString(if (ok) R.string.downloads_saved else R.string.downloads_failed),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                                MessageAction.OPEN_MEDIA -> msg.attachments.firstOrNull()?.let { att ->
                                    scope.launch {
                                        runCatching {
                                            val f = downloadPossiblyDecrypted(
                                                context, vm, att.id, att.fileName.ifBlank { att.id },
                                                if (timeline.isSecretChat) timeline.secretKey else null
                                            )
                                            openFile(context, f, att.contentType)
                                        }
                                    }
                                }
                            }
                        }
                    )
                }
            } else if (!canPost) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        stringResource(R.string.chat_readonly_channel),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (voice.state == "locked") {
                VoiceLockedPanel(voice, sending, onAskDiscard = { confirmDiscardVoice = true })
            } else if (voice.state == "preview") {
                VoicePreviewPanel(voice, sending)
            } else if (!selectionMode) {
                if (voice.state == "holding") {
                    VoiceHoldingBanner(voice, holdCancelled)
                }
                replyTo?.let { target ->
                    ReplyComposerBar(
                        target = target, chat = chatInfo, selfId = selfId,
                        onClick = { jumpTo = target.id },
                        onCancel = { replyTo = null }
                    )
                }
                // Лимит — по разметке (её длину видит сервер), а не по видимому тексту.
                val bodyLength = remember(textState.version) { textState.markdown().length }
                if (bodyLength > MAX_MESSAGE_LENGTH * 9 / 10) {
                    // #156: счётчик, когда текст близок к лимиту или превышает его (уйдёт несколькими сообщениями).
                    Text(
                        stringResource(R.string.compose_length_counter, bodyLength, MAX_MESSAGE_LENGTH),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                }
                // #169: ровно один эмодзи в поле → подсказки стикеров (кроме SECRET).
                if (!timeline.isSecretChat) {
                    StickerSuggestionsRow(vm, textState.text.toString()) { sticker ->
                        textState.clearText()
                        sendStickerById(sticker.id)
                    }
                }
                ChatComposer(
                    state = textState,
                    panelOpen = panelOpen,
                    onTogglePanel = {
                        if (panelOpen) {
                            panelOpen = false
                            textState.requestFocusAndShowKeyboard()
                        } else {
                            panelOpen = true
                            textState.hideKeyboard()
                            keyboardController?.hide()
                        }
                    },
                    onFieldFocused = { if (panelOpen) panelOpen = false },
                    onAttach = {
                        panelOpen = false
                        textState.hideKeyboard()
                        keyboardController?.hide()
                        showAttachSheet = true
                    },
                    onMediaReceived = { received ->
                        // #168: одиночная картинка-стикер из клавиатуры (WebP / PNG с альфой) —
                        // в приватный пак «Из клавиатуры» и отправка стикером. В SECRET не грузим
                        // на сервер (содержимое ушло бы открыто) — там прежнее превью медиа.
                        val serverId = vm.api.server?.id
                        val uid = selfId
                        if (received.size == 1 && !timeline.isSecretChat && serverId != null && uid != null) {
                            val uri = received.first()
                            scope.launch {
                                val bytes = withContext(Dispatchers.IO) {
                                    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                                }
                                val stickerId = if (bytes != null && ru.spiritus.android.core.KeyboardStickers.looksLikeSticker(bytes)) {
                                    val mime = context.contentResolver.getType(uri) ?: "image/webp"
                                    runCatching {
                                        ru.spiritus.android.data.KeyboardStickerImporter(context, vm.api, serverId, uid)
                                            .import(bytes, mime, context.getString(R.string.keyboard_sticker_pack))
                                    }.onFailure { ru.spiritus.android.core.AppLog.w("kb-sticker", "import failed", it) }
                                        .getOrNull()
                                } else null
                                if (stickerId != null) sendStickerById(stickerId)
                                else openPreviewFor(received, previewCaptionFromInput(textState.markdown()))
                            }
                        } else {
                            openPreviewFor(received, previewCaptionFromInput(textState.markdown()))
                        }
                    },
                    canSend = textState.text.isNotBlank() || pendingUris.isNotEmpty(),
                    sending = textSending,
                    onSend = { sendText() },
                    recordButton = {
                        RecordButton(
                            recordMode = recordMode,
                            holding = voice.state == "holding",
                            holdCancelled = holdCancelled,
                            holdLockedZone = holdLockedZone,
                            onHoldZones = { c, l -> holdCancelled = c; holdLockedZone = l },
                            onStart = { mode -> if (mode == "voice") startVoiceRecording() else startVideoHold() },
                            onEnd = { modeAtStart, started, cancelled, locked, heldMs ->
                                if (modeAtStart == "voice") {
                                    if (started) onRecordHoldEnd(cancelled, locked, heldMs)
                                } else {
                                    if (started) {
                                        onVideoHoldEnd(cancelled, locked, heldMs)
                                    } else if (heldMs < 250 && !lastStartAskedPermission) {
                                        vm.setRecordMode("voice")
                                        scope.launch {
                                            snackbar.showSnackbar(context.getString(R.string.record_hold_voice_hint))
                                        }
                                    }
                                }
                            }
                        )
                    }
                )
                // #27: подсказки участников при вводе «@» — только в групповых чатах и каналах;
                // в 1-на-1 (DIRECT/SECRET) и «Избранном» «@ник» — обычный текст, подсказок нет.
                if (!panelOpen && (chatInfo?.type == "GROUP" || chatInfo?.type == "CHANNEL")) {
                    val mentionQuery = remember(textState.text.toString(), textState.selection) {
                        findActiveMention(textState.text.toString(), textState.selection.start)
                    }
                    val mentionCandidates = remember(chatInfo?.participants, mentionQuery?.query, selfId) {
                        val q = mentionQuery
                        if (q == null) emptyList()
                        else filterMentionCandidates(chatInfo?.participants ?: emptyList(), selfId, q.query)
                    }
                    MentionSuggestionsRow(vm = vm, candidates = mentionCandidates) { picked ->
                        val q = mentionQuery
                        if (q != null) {
                            textState.edit {
                                replace(q.start, q.end, "@${picked.username} ")
                                placeCursorBeforeCharAt(q.start + picked.username.length + 2)
                            }
                        }
                    }
                }
            }
            // Панель закрывается по тапу в основное поле ввода (onFieldFocused), а не по самому факту
            // появления клавиатуры: иначе поиск внутри панели стикеров открывает IME и тут же прячет панель.
            // Integrated emoji/sticker panel (spec section 10) + sticker suggestions (10.4)
            StickerSuggestionsRow(
                vm = vm, text = textState.text.toString(), enabled = !timeline.isSecretChat, visible = !panelOpen,
                onPick = { packId, sticker ->
                    sending = true
                    scope.launch {
                        try {
                            vm.settings.pushStickerRecent("$packId:${sticker.id}")
                            val outcome = vm.repo.enqueue(SendSpec(
                                chatId = chatId,
                                stickerId = sticker.id,
                                replyToMessageId = replyTo?.id
                            ))
                            applySendOutcome(outcome)
                            if (outcome !is SendOutcome.Failed) textState.clearText()
                        } finally {
                            sending = false
                        }
                    }
                }
            )
            if (panelOpen) {
                MessagePanel(
                    vm = vm,
                    onEmojiPick = { emoji ->
                        textState.edit {
                            val at = selection.min
                            replace(selection.min, selection.max, emoji)
                            placeCursorBeforeCharAt(at + emoji.length)
                        }
                    },
                    onStickerPick = { _, stickerId -> sendStickerById(stickerId) },
                    onOpenStickerPack = { packId -> onOpenStickerPack(packId) }
                )
            }

        }
    }
    // Оверлей кружка — поверх всего экрана (включая шапку и поле ввода): фон недоступен.
    if (video.state == "holding" || video.state == "locked" || video.state == "preview") {
        VideoNoteOverlay(video, holdCancelled, sending)
    }
    }

    if (showAttachSheet) {
        AttachGallerySheet(
            onDismiss = { showAttachSheet = false },
            onCameraClick = {
                showAttachSheet = false
                if (AppPermissions.has(context, Manifest.permission.CAMERA)) launchCamera() else requestCameraForPhoto()
            },
            onSystemPickerClick = {
                showAttachSheet = false
                photoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onFileClick = {
                showAttachSheet = false
                fileLauncher.launch(arrayOf("*/*"))
            },
            onConfirm = { uris ->
                showAttachSheet = false
                openPreviewFromInput(uris)
            }
        )
    }

    fun sendFromPreview(selectedUris: List<Uri>, asFiles: Boolean) {
        val captionText = previewCaption.text.trim()
        // Окно закрываем сразу: прогресс и отмена показываются в ленте (комментарий к #84).
        previewUris = null
        sending = true
        scope.launch {
            try {
                val ok = sendNow(captionText, selectedUris, compressImages, asFiles)
                if (shouldClearInputAfterAttachSend(ok)) {
                    textState.clearText()
                }
                // Неудача: строка уже в очереди со статусом error — ретрай из ленты (#31).
            } finally {
                sending = false
            }
        }
    }

    previewUris?.let { uris ->
        AttachPreviewDialog(
            uris = uris,
            index = previewIndex,
            onIndexChange = { previewIndex = it },
            caption = previewCaption,
            onCaptionChange = { previewCaption = it },
            compress = compressImages,
            onCompressChange = { compressImages = it },
            sending = sending,
            onDismiss = { previewUris = null },
            onSend = { selectedUris -> sendFromPreview(selectedUris, asFiles = false) },
            onSendAsFiles = { selectedUris -> sendFromPreview(selectedUris, asFiles = true) },
            onReplace = { i, newUri ->
                previewUris = previewUris?.toMutableList()?.also { list -> if (i in list.indices) list[i] = newUri }
            }
        )
    }



    // Диалоги сообщения — ChatDialogs.kt.
    editingFor?.let { msg ->
        EditMessageDialog(msg, onDismiss = { editingFor = null }) { newBody ->
            scope.launch {
                try {
                    val updated = vm.api.editMessage(chatId, msg.id, newBody)
                    timeline.messages = timeline.messages.map { if (it.id == msg.id) updated else it }
                } catch (e: Exception) {
                    snackbar.showSnackbar(apiErrorText(context, e))
                }
            }
        }
    }

    deleteFor?.let { msg ->
        ConfirmDeleteDialog(stringResource(R.string.chat_delete_confirm), onDismiss = { deleteFor = null }) {
            scope.launch {
                try {
                    val updated = vm.api.deleteMessage(chatId, msg.id)
                    timeline.messages = timeline.messages.map { if (it.id == msg.id) updated else it }
                } catch (e: Exception) {
                    snackbar.showSnackbar(apiErrorText(context, e))
                }
            }
            deleteFor = null
        }
    }

    // Удаление выбранных (#10): сервер разрешает удалять только свои сообщения.
    if (deleteSelectionConfirm) {
        ConfirmDeleteDialog(
            text = stringResource(R.string.chat_delete_selected_confirm, deletableSelected.size),
            onDismiss = { deleteSelectionConfirm = false }
        ) {
            deleteSelectionConfirm = false
            val targets = deletableSelected
            val skipped = selectedIds.size - targets.size
            selectedIds = emptySet()
            scope.launch {
                for (m in targets) {
                    try {
                        val updated = vm.api.deleteMessage(chatId, m.id)
                        timeline.messages = timeline.messages.map { if (it.id == m.id) updated else it }
                    } catch (e: Exception) {
                        snackbar.showSnackbar(apiErrorText(context, e))
                    }
                }
                if (skipped > 0) snackbar.showSnackbar(context.getString(R.string.chat_delete_own_only))
            }
        }
    }

    // #85: настройки уведомлений чата применяются сразу.
    fun applyNotificationSettings(
        muted: Boolean? = null, mutedUntil: String? = null,
        preview: Boolean? = null, sound: Boolean? = null, vibrate: Boolean? = null
    ) {
        scope.launch {
            runCatching { vm.api.updateNotificationSettings(chatId, muted, mutedUntil, preview, sound, vibrate) }
                .onSuccess { timeline.chat = it }
                .onFailure { snackbar.showSnackbar(apiErrorText(context, it)) }
        }
    }

    if (notificationsOpen) {
        timeline.chat?.let { chat ->
            ChatNotificationDialog(
                chat = chat,
                onDismiss = { notificationsOpen = false },
                onMute = { muted, until ->
                    applyNotificationSettings(muted = muted, mutedUntil = if (muted) until else null)
                },
                onTogglePreview = { applyNotificationSettings(preview = it) },
                onToggleSound = { applyNotificationSettings(sound = it) },
                onToggleVibrate = { applyNotificationSettings(vibrate = it) }
            )
        }
    }

    // #72: выход из группы/канала.
    if (leaveChatConfirm) {
        ConfirmDialog(
            title = stringResource(if (chatInfo?.type == "CHANNEL") R.string.chat_leave_channel else R.string.chat_leave_group),
            text = stringResource(R.string.chat_leave_confirm),
            confirmText = stringResource(R.string.chat_leave_action),
            onDismiss = { leaveChatConfirm = false },
            onConfirm = {
                leaveChatConfirm = false
                scope.launch {
                    try {
                        vm.api.leaveChat(chatId)
                        onBack()
                    } catch (e: Exception) {
                        snackbar.showSnackbar(apiErrorText(context, e))
                    }
                }
            }
        )
    }

    // #72: удаление группы/канала владельцем.
    if (deleteChatConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.chat_delete_chat),
            text = stringResource(R.string.chat_delete_chat_confirm),
            confirmText = stringResource(R.string.common_delete),
            onDismiss = { deleteChatConfirm = false },
            onConfirm = {
                deleteChatConfirm = false
                scope.launch {
                    try {
                        vm.api.deleteChat(chatId)
                        onBack()
                    } catch (e: Exception) {
                        snackbar.showSnackbar(apiErrorText(context, e))
                    }
                }
            }
        )
    }

    // #7: очистка истории чата.
    if (clearHistoryConfirm) {
        ConfirmDeleteDialog(
            text = stringResource(R.string.chat_clear_history_confirm),
            onDismiss = { clearHistoryConfirm = false }
        ) {
            clearHistoryConfirm = false
            scope.launch {
                try {
                    vm.api.clearHistory(chatId)
                    timeline.resetForReload()
                    timeline.loadInitial()
                } catch (e: Exception) {
                    snackbar.showSnackbar(apiErrorText(context, e))
                }
            }
        }
    }

    if (confirmDiscardVoice) {
        ConfirmDeleteDialog(stringResource(R.string.record_delete_confirm), onDismiss = { confirmDiscardVoice = false }) {
            confirmDiscardVoice = false
            voice.discard()
        }
    }

    receiptsFor?.let { msg ->
        ReadReceiptsDialog(vm, chatId, msg, onDismiss = { receiptsFor = null }, onOpenProfile = onOpenUser)
    }

    // Кто поставил реакцию (#59) — ReactionUsersSheet.kt.
    reactionUsersFor?.let { (msg, emoji) ->
        ReactionUsersSheet(
            vm = vm,
            chatId = chatId,
            msg = msg,
            initialEmoji = emoji,
            onDismiss = { reactionUsersFor = null },
            onOpenProfile = onOpenUser
        )
    }

    previewImage?.let { att ->
        val chatImages = remember(timeline.displayMessages) {
            timeline.displayMessages.flatMap { m -> m.attachments.filter { it.isImage && !it.isSticker } }
        }
        MediaViewer(
            vm = vm,
            images = chatImages,
            initial = att,
            secretKey = if (timeline.isSecretChat) timeline.secretKey else null,
            onDismiss = { previewImage = null },
            onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        )
    }

    // Окно стикерпака по тапу на стикер — StickerScreens.kt; «Открыть пак» уходит в навигацию.
    stickerPackSheetId?.let { pid ->
        StickerPackSheet(
            vm = vm,
            packId = pid,
            onDismiss = { stickerPackSheetId = null },
            // #170: тап по стикеру в окне пака отправляет его; в SECRET-чатах стикеры запрещены.
            onSendSticker = if (timeline.isSecretChat) null else { stickerId ->
                stickerPackSheetId = null
                sendStickerById(stickerId)
            },
            onOpenFull = {
                stickerPackSheetId = null
                onOpenStickerPack(pid)
            }
        )
    }
}

internal fun formatDurationRecording(sec: Int): String = formatDuration(sec)

@Composable
internal fun ReceiptRow(vm: MainViewModel, userId: String, name: String, avatarUrl: String?, lastReadAt: String?, updatedAt: String? = null, onClick: (() -> Unit)? = null) {
    val locale = rememberLocale()
    // #247: аватарка с версией профиля (сброс кэша при смене), тап по строке — профиль.
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarCircle(displayName = name, avatarUrl = avatarUrl?.let { vm.api.absoluteUrl(it) }, size = 36.dp, authenticated = false, version = updatedAt)
        Column(Modifier.padding(start = 10.dp)) {
            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (lastReadAt != null) {
                Text(
                    formatFullDateTime(lastReadAt, locale),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun FilterChipButton(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) }
    )
}

@Composable
internal fun DialogRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null)
        Text(label, modifier = Modifier.padding(start = 16.dp))
    }
}
