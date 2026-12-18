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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseHub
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

internal data class FailedSend(
    val id: String,
    val body: String?,
    val uris: List<Uri>,
    val stickerId: String?
)

/** Оптимистично показанная отправка медиа (#73): локальное превью, прогресс загрузки и отмена. */
internal data class PendingSend(
    val id: String,
    val uri: Uri,
    val progress: Float?,
    val job: kotlinx.coroutines.Job
)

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

    val textState = remember(chatId) { androidx.compose.foundation.text.input.TextFieldState() }
    var panelOpen by remember { mutableStateOf(false) }
    var headerMenuOpen by remember { mutableStateOf(false) }
    var compressImages by remember { mutableStateOf(true) }
    val keyboardController = LocalSoftwareKeyboardController.current
    var pendingUris by remember(chatId) { mutableStateOf<List<Uri>>(emptyList()) }
    var sending by remember { mutableStateOf(false) }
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
            previewCaptionFromInput(textState.text.toString())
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
    var deleteSelectionConfirm by remember { mutableStateOf(false) }
    val selectionMode = selectedIds.isNotEmpty()
    val selectedMessages = timeline.displayMessages.filter { it.id in selectedIds }
    val deletableSelected = selectedMessages.filter { it.senderId == selfId && !it.deleted }
    // Кто поставил реакцию (#59): сообщение + выбранный эмодзи (null — вкладка «Все»).
    var reactionUsersFor by remember { mutableStateOf<Pair<MessageResponse, String?>?>(null) }
    var previewImage by remember { mutableStateOf<AttachmentResponse?>(null) }
    var showVideoRecorder by remember { mutableStateOf(false) }
    var failedSends by remember(chatId) { mutableStateOf<List<FailedSend>>(emptyList()) }
    // #73: отправляемые медиа показываются сразу с локальным превью и прогрессом.
    var pendingSends by remember(chatId) { mutableStateOf<List<PendingSend>>(emptyList()) }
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

    suspend fun uploadAndSendVideo(file: File, durationSec: Int): Boolean {
        return try {
            val att = if (timeline.chat?.type == "SECRET" && timeline.secretKey != null) {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                vm.api.uploadAttachmentBytes(
                    SecretCrypto.encryptFile(timeline.secretKey!!, bytes), file.name, "video/mp4",
                    kind = "VIDEO_MESSAGE", durationSec = durationSec.coerceIn(1, 180)
                )
            } else {
                // #84: кружок грузим из кэша частями, не целиком в память и не одним запросом.
                vm.api.uploadFileChunked(file, kind = "VIDEO_MESSAGE", durationSec = durationSec.coerceIn(1, 180))
            }
            val nonce = if (timeline.chat?.type == "SECRET" && timeline.secretKey != null) {
                SecretCrypto.encryptText(timeline.secretKey!!, "").nonce
            } else null
            val msg = vm.api.sendMessage(chatId, null, listOf(att.id), null, nonce = nonce, replyToMessageId = replyTo?.id)
            timeline.messages = timeline.messages + msg
            replyTo = null
            timeline.markReadUpTo(msg.createdAt)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            snackbar.showSnackbar(apiErrorText(context, e))
            false
        }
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
        return try {
            val att = if (timeline.chat?.type == "SECRET" && timeline.secretKey != null) {
                val (bytes, name, mime) = withContext(Dispatchers.IO) {
                    Triple(file.readBytes(), file.name, "audio/mp4")
                }
                vm.api.uploadAttachmentBytes(
                    SecretCrypto.encryptFile(timeline.secretKey!!, bytes), name, mime,
                    kind = "VOICE", durationSec = durationSec.coerceIn(1, 180)
                )
            } else {
                vm.api.uploadFile(
                    file, kind = "VOICE", durationSec = durationSec.coerceIn(1, 180),
                    waveform = WaveformCodec.encode(levels)
                )
            }
            val voiceNonce = if (timeline.chat?.type == "SECRET" && timeline.secretKey != null) {
                SecretCrypto.encryptText(timeline.secretKey!!, "").nonce
            } else null
            val msg = vm.api.sendMessage(chatId, null, listOf(att.id), null, nonce = voiceNonce, replyToMessageId = replyTo?.id)
            timeline.messages = timeline.messages + msg
            replyTo = null
            timeline.markReadUpTo(msg.createdAt)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            snackbar.showSnackbar(apiErrorText(context, e))
            false
        }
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
    LaunchedEffect(timeline.displayMessages.lastOrNull()?.id) {
        val last = timeline.displayMessages.lastOrNull() ?: return@LaunchedEffect
        if (last.id == lastMessageId) return@LaunchedEffect
        val firstLoad = lastMessageId == null
        lastMessageId = last.id
        val nearBottom = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
            ?.let { it >= timeline.displayMessages.lastIndex - 2 } ?: true
        val ownLast = last.senderId == selfId
        if (firstLoad || ownLast || nearBottom) {
            listState.scrollToItem(timeline.displayMessages.lastIndex)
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
    LaunchedEffect(listState.layoutInfo.viewportSize.height) {
        val h = listState.layoutInfo.viewportSize.height
        android.util.Log.d("ChatScroll71", "LaunchedEffect h=$h msgs=${timeline.displayMessages.size}")
        if (h > 0 && timeline.displayMessages.isNotEmpty()) {
            val fullSize = context.resources.displayMetrics.heightPixels
            val keyboardOpenDp = 200
            val keyboardOpenPx = keyboardOpenDp * context.resources.displayMetrics.density.toInt()
            val maxPx = fullSize - keyboardOpenPx
            if (h < maxPx) {
                android.util.Log.d("ChatScroll71", "SCROLL AUTO to ${timeline.displayMessages.lastIndex} (h=$h < max=$maxPx)")
                listState.scrollToItem(timeline.displayMessages.lastIndex)
            }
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
     * #84: загрузка файла в секретном чате частями: читаем и шифруем по кускам (формат как у
     * SecretCrypto.encryptFile: iv(12) || AES-GCM), не держя весь файл и его шифр в памяти.
     */
    suspend fun uploadEncryptedChunked(
        key: ByteArray,
        uri: Uri,
        onProgress: ((written: Long, total: Long) -> Unit)? = null
    ): AttachmentResponse {
        val plainSize = withContext(Dispatchers.IO) {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }
        if (plainSize <= 0) error("unknown size for $uri")
        val (fileName, mime) = withContext(Dispatchers.IO) {
            val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                ?: (uri.lastPathSegment?.substringAfterLast('/') ?: "file")
            name to (context.contentResolver.getType(uri) ?: "application/octet-stream")
        }
        val total = plainSize + 28 // iv(12) + GCM tag(16)
        var session: ru.spiritus.android.data.UploadStatusResponse? = null
        try {
            session = try {
                vm.api.startUpload(fileName, mime, total, kind = null, durationSec = null)
            } catch (e: ru.spiritus.android.data.ApiException) {
                // Старый сервер без resumable-загрузки (404/405): как раньше — целиком в память.
                if (e.status == 404 || e.status == 405) {
                    val (bytes, name, m) = withContext(Dispatchers.IO) { readUriParts(context, uri) }
                    return vm.api.uploadAttachmentBytes(ru.spiritus.android.core.SecretCrypto.encryptFile(key, bytes), name, m)
                }
                throw e
            }
            val s = session!!
            var offset = s.receivedSize
            withContext(Dispatchers.IO) {
                val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
                val iv = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
                cipher.init(
                    javax.crypto.Cipher.ENCRYPT_MODE,
                    javax.crypto.spec.SecretKeySpec(key, "AES"),
                    javax.crypto.spec.GCMParameterSpec(128, iv)
                )
                if (offset == 0L) cipher.update(iv)
                else cipher.skipOutput(offset.toInt()) // возобновление после обрыва: пропускаем уже отправленные байты шифра
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(ru.spiritus.android.data.ApiClient.CHUNK_SIZE)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        val out = cipher.update(buf, 0, n)
                        if (out.isNotEmpty()) {
                            offset = vm.api.pushChunk(s.uploadId, offset, out).receivedSize
                            onProgress?.invoke(offset, total)
                        }
                    }
                } ?: error("cannot open $uri")
                val tail = cipher.doFinal()
                if (tail.isNotEmpty()) {
                    offset = vm.api.pushChunk(s.uploadId, offset, tail).receivedSize
                    onProgress?.invoke(offset, total)
                }
            }
            return vm.api.finishUpload(s.uploadId)
        } finally {
            // Если шифрование/отправка не завершились complete-ом — освобождаем сессию на сервере.
            session?.let { runCatching { vm.api.cancelUpload(it.uploadId) } }
        }
    }

    /** Sends [bodyText] with [uris] (encrypting in SECRET chats). Returns success. */
    suspend fun sendNow(bodyText: String, rawUris: List<Uri>, compress: Boolean = true): Boolean {
        val secret = timeline.chat?.type == "SECRET"
        val key = timeline.secretKey
        if (secret && key == null) {
            snackbar.showSnackbar(context.getString(R.string.secret_wait_peer))
            return false
        }
        return try {
            // #73/#84-коммент: превью с прогрессом появляется сразу, ещё до сжатия и загрузки.
            val job = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]
            val pendings = if (job == null) emptyList() else rawUris.mapIndexed { index, uri ->
                PendingSend("pending-${System.currentTimeMillis()}-$index-${uri.hashCode()}", uri, null, job)
            }
            pendingSends = pendingSends + pendings
            val ids = mutableListOf<String>()
            try {
                val uris = if (compress) rawUris.map { MediaCompress.prepare(context, it) } else rawUris
                for ((index, uri) in uris.withIndex()) {
                    val pendingId = pendings.getOrNull(index)?.id
                    val att = if (secret && key != null) {
                        // #84: в секретных чатах тоже грузим частями — шифруем по кускам,
                        // не читая весь файл (и его шифр) целиком в память.
                        uploadEncryptedChunked(key, uri) { done, total ->
                            if (pendingId != null) pendingSends = pendingSends.map {
                                if (it.id == pendingId) it.copy(progress = if (total > 0) done.toFloat() / total else null) else it
                            }
                        }
                    } else {
                        vm.api.uploadAttachment(uri) { done, total ->
                            if (pendingId != null) pendingSends = pendingSends.map {
                                if (it.id == pendingId) it.copy(progress = if (total > 0) done.toFloat() / total else null) else it
                            }
                        }
                    }
                    ids += att.id
                }
            } finally {
                val pendingIds = pendings.map { it.id }.toSet()
                pendingSends = pendingSends.filterNot { it.id in pendingIds }
            }
            val (sendBody, nonce) = when {
                secret && key != null && bodyText.isNotEmpty() -> {
                    val enc = SecretCrypto.encryptText(key, bodyText)
                    enc.bodyBase64 to enc.nonce
                }
                secret && key != null -> null to SecretCrypto.encryptText(key, "").nonce
                else -> bodyText.ifEmpty { null } to null
            }
            val msg = vm.api.sendMessage(chatId, sendBody, ids.ifEmpty { null }, null, nonce = nonce, replyToMessageId = replyTo?.id)
            timeline.messages = timeline.messages + msg
            replyTo = null
            timeline.markReadUpTo(msg.createdAt)
            true
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            snackbar.showSnackbar(apiErrorText(context, e))
            false
        }
    }

    fun sendText() {
        val body = textState.text.toString().trim()
        if ((body.isEmpty() && pendingUris.isEmpty()) || sending) return
        sending = true
        val toSend = pendingUris
        scope.launch {
            try {
                val ok = sendNow(body, toSend)
                if (ok) {
                    textState.clearText()
                    pendingUris = emptyList()
                } else {
                    failedSends = failedSends + FailedSend(
                        id = "failed-${System.currentTimeMillis()}",
                        body = body.ifEmpty { null },
                        uris = toSend,
                        stickerId = null
                    )
                }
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
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {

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
                            itemsIndexed(timeline.displayMessages, key = { _, m -> m.id }) { index, message ->
                                val prevDay = if (index > 0) dayKeyOf(timeline.displayMessages[index - 1].createdAt) else null
                                val curDay = dayKeyOf(message.createdAt)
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
                                    onClick = { if (selectionMode) selectedIds = selectedIds.toggle(message.id) },
                                    autoPlayVoiceId = autoPlayVoiceId,
                                    onVoiceFinished = { finishedId ->
                                        val idx = voiceOrder.indexOf(finishedId)
                                        // #42: последнее голосовое не остаётся в режиме автозапуска.
                                        autoPlayVoiceId = if (idx >= 0 && idx < voiceOrder.lastIndex) voiceOrder[idx + 1] else null
                                    },
                                    onVoiceUserPlay = { playedId -> autoPlayVoiceId = playedId },
                                    onOpenStickerPack = onOpenStickerPack,
                                    onLongClick = {
                                        if (selectionMode) selectedIds = selectedIds.toggle(message.id)
                                        else selectedIds = setOf(message.id)
                                    },
                                    onImageClick = { previewImage = it },
                                    onComments = { onOpenComments(message.id, message.body) },
                                    onReplyClick = { jumpTo = it },
                                    onReact = { emoji -> react(message, emoji) },
                                    onShowReactionUsers = { emoji -> reactionUsersFor = message to emoji },
                                    onOpenUser = onOpenUser
                                )
                                }
                            }
                            items(pendingSends, key = { it.id }) { pending ->
                                PendingImageBubble(
                                    uri = pending.uri,
                                    progress = pending.progress,
                                    onCancel = {
                                        pendingSends = pendingSends.filterNot { it.id == pending.id }
                                        pending.job.cancel()
                                    }
                                )
                            }
                            items(failedSends, key = { it.id }) { failed ->
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    MessageBubble(
                                        vm = vm,
                                        message = MessageResponse(
                                            id = failed.id,
                                            chatId = chatId,
                                            senderId = selfId ?: "",
                                            body = failed.body,
                                            createdAt = java.time.Instant.now().toString(),
                                            attachments = emptyList()
                                        ),
                                        chat = chatInfo,
                                        selfId = selfId,
                                        onLongClick = { },
                                        onImageClick = { },
                                        onComments = { }
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            stringResource(R.string.failed_not_sent),
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        TextButton(onClick = {
                                            failedSends = failedSends - failed
                                            scope.launch {
                                                val ok = if (failed.stickerId != null) {
                                                    runCatching {
                                                        val m = vm.api.sendMessage(chatId, null, null, null, stickerId = failed.stickerId)
                                                        timeline.messages = timeline.messages + m
                                                        timeline.markReadUpTo(m.createdAt)
                                                        true
                                                    }.getOrDefault(false)
                                                } else {
                                                    sendNow(failed.body ?: "", failed.uris)
                                                }
                                                if (!ok) failedSends = failedSends + failed
                                            }
                                        }) { Text(stringResource(R.string.common_retry)) }
                                        TextButton(onClick = {
                                            failedSends = failedSends - failed
                                        }) { Text(stringResource(R.string.common_delete)) }
                                    }
                                }
                            }
                        }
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
                                MessageAction.EDIT -> editingFor = msg
                                MessageAction.COPY -> {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("message", msg.body))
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
                ChatComposer(
                    state = textState,
                    panelOpen = panelOpen,
                    onTogglePanel = {
                        if (panelOpen) {
                            panelOpen = false
                            keyboardController?.show()
                        } else {
                            panelOpen = true
                            keyboardController?.hide()
                        }
                    },
                    onFieldFocused = { },
                    onAttach = {
                        panelOpen = false
                        keyboardController?.hide()
                        showAttachSheet = true
                    },
                    onMediaReceived = { received ->
                        openPreviewFor(received, previewCaptionFromInput(textState.text.toString()))
                    },
                    canSend = textState.text.isNotBlank() || pendingUris.isNotEmpty(),
                    sending = sending,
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
            // Клавиатура появилась (тап в поле) — панель эмодзи/стикеров закрываем.
            LaunchedEffect(isImeVisible) { if (isImeVisible && panelOpen) panelOpen = false }
            // Integrated emoji/sticker panel (spec section 10) + sticker suggestions (10.4)
            StickerSuggestionsRow(
                vm = vm, text = textState.text.toString(), enabled = !timeline.isSecretChat, visible = !panelOpen,
                onPick = { packId, sticker ->
                    sending = true
                    scope.launch {
                        try {
                            vm.settings.pushStickerRecent("$packId:${sticker.id}")
                            val msg = vm.api.sendMessage(chatId, null, null, null, stickerId = sticker.id, replyToMessageId = replyTo?.id)
                            timeline.messages = timeline.messages + msg
                            replyTo = null
                            timeline.markReadUpTo(msg.createdAt)
                            textState.clearText()
                        } catch (e: Exception) {
                            snackbar.showSnackbar(apiErrorText(context, e))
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
                    onStickerPick = { packId, stickerId ->
                        sending = true
                        scope.launch {
                            try {
                                val msg = vm.api.sendMessage(chatId, null, null, null, stickerId = stickerId, replyToMessageId = replyTo?.id)
                                timeline.messages = timeline.messages + msg
                                replyTo = null
                                timeline.markReadUpTo(msg.createdAt)
                            } catch (e: Exception) {
                                snackbar.showSnackbar(apiErrorText(context, e))
                            } finally {
                                sending = false
                            }
                        }
                    },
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
            onSend = {
                val toSend = uris
                val captionText = previewCaption.text.trim()
                // Окно закрываем сразу: прогресс и отмена показываются в ленте (комментарий к #84).
                previewUris = null
                sending = true
                scope.launch {
                    try {
                        val ok = sendNow(captionText, toSend, compressImages)
                        if (shouldClearInputAfterAttachSend(ok)) {
                            textState.clearText()
                        } else {
                            failedSends = failedSends + FailedSend(
                                id = "failed-${System.currentTimeMillis()}",
                                body = captionText.ifEmpty { null },
                                uris = toSend,
                                stickerId = null
                            )
                        }
                    } finally {
                        sending = false
                    }
                }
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
        ReadReceiptsDialog(vm, chatId, msg, onDismiss = { receiptsFor = null })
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
}

internal fun formatDurationRecording(sec: Int): String = formatDuration(sec)

@Composable
internal fun ReceiptRow(vm: MainViewModel, userId: String, name: String, avatarUrl: String?, lastReadAt: String?) {
    val locale = rememberLocale()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarCircle(displayName = name, avatarUrl = avatarUrl?.let { vm.api.absoluteUrl(it) }, size = 36.dp, authenticated = false)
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
