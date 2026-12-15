@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package ru.spiritus.android.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import android.media.MediaScannerConnection
import android.provider.MediaStore
import android.content.ContentValues
import android.widget.Toast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.RangeSlider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.ui.components.AttachmentAspectStore
import ru.spiritus.android.ui.components.AttachmentCache
import ru.spiritus.android.ui.components.AvatarCircle
import ru.spiritus.android.ui.components.EmptyPlaceholder
import ru.spiritus.android.ui.components.RemoteImage
import ru.spiritus.android.ui.components.EmojiPickerSheet
import ru.spiritus.android.ui.components.insertEmoji
import ru.spiritus.android.ui.components.apiErrorText
import ru.spiritus.android.ui.components.avatarColorFor
import ru.spiritus.android.ui.components.formatChatListTime
import ru.spiritus.android.ui.components.formatDateOnly
import ru.spiritus.android.ui.components.formatDuration
import ru.spiritus.android.ui.components.formatFileSize
import ru.spiritus.android.ui.components.formatFullDateTime
import ru.spiritus.android.ui.components.formatTimeOfDay
import ru.spiritus.android.ui.components.presenceLabel
import ru.spiritus.android.ui.components.rememberLocale
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private data class FailedSend(
    val id: String,
    val body: String?,
    val uris: List<Uri>,
    val stickerId: String?
)

// ---------------- Chat screen ----------------

private fun dayKeyOf(iso: String?): LocalDate? =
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
    onForward: (messageId: String) -> Unit,
    onOpenStickerPack: (String) -> Unit = {},
    initialShare: SharePayload? = null,
    onShareConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id
    val sseState by SseHub.connectionState.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var chat by remember(chatId) { mutableStateOf<ChatResponse?>(null) }
    val currentServerForSecret by vm.currentServer.collectAsState()
    val secretSession = remember(chatId, currentServerForSecret?.id) {
        currentServerForSecret?.id?.let { SecretSession(vm.sessions, it) }
    }
    var secretKey by remember(chatId) { mutableStateOf<ByteArray?>(null) }
    var highlightedMessageId by remember(chatId) { mutableStateOf<String?>(null) }
    var receiptsFor by remember { mutableStateOf<MessageResponse?>(null) }
    var messages by remember(chatId) { mutableStateOf<List<MessageResponse>>(emptyList()) }
    var loading by remember(chatId) { mutableStateOf(true) }
    var loadingOlder by remember(chatId) { mutableStateOf(false) }
    var reachedStart by remember(chatId) { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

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

    var menuFor by remember { mutableStateOf<MessageResponse?>(null) }
    var editingFor by remember { mutableStateOf<MessageResponse?>(null) }
    var editText by remember { mutableStateOf("") }
    var deleteFor by remember { mutableStateOf<MessageResponse?>(null) }
    var previewImage by remember { mutableStateOf<AttachmentResponse?>(null) }
    var showVideoRecorder by remember { mutableStateOf(false) }
    var failedSends by remember(chatId) { mutableStateOf<List<FailedSend>>(emptyList()) }
    var autoPlayVoiceId by remember { mutableStateOf<String?>(null) }
    // Последний запуск записи упёрся в запрос разрешения: короткий тап не должен менять режим.
    var lastStartAskedPermission by remember { mutableStateOf(false) }

    fun markReadUpTo(lastIso: String?) {
        if (lastIso != null) scope.launch { vm.api.markRead(chatId, lastIso) }
    }

    // Voice recording states (spec section 11 hold flow; video states below).
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordingFile by remember { mutableStateOf<File?>(null) }
    var recordingSec by remember { mutableIntStateOf(0) }
    var recState by remember { mutableStateOf("idle") } // idle|holding|locked|preview
    var recorderPaused by remember { mutableStateOf(false) }
    var holdCancelled by remember { mutableStateOf(false) }
    var holdLockedZone by remember { mutableStateOf(false) }
    var confirmDiscardVoice by remember { mutableStateOf(false) }
    var trimStartFrac by remember { mutableFloatStateOf(0f) }
    var trimEndFrac by remember { mutableFloatStateOf(1f) }
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var previewPlaying by remember { mutableStateOf(false) }
    var previewPosMs by remember { mutableIntStateOf(0) }
    // Уровни громкости записи (0..1, раз в ~80 мс) — живая волна и `waveform` вложения.
    var recLevels by remember { mutableStateOf<List<Float>>(emptyList()) }
    val recordMode by vm.recordMode.collectAsState()

    // Video-note (кружок) hold recording, in-chat overlay (spec 11.4-11.6).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var videoState by remember { mutableStateOf("idle") } // idle|holding|locked|preview
    var videoLensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_FRONT) }
    var videoProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var videoRecording by remember { mutableStateOf<Recording?>(null) }
    var videoFile by remember { mutableStateOf<File?>(null) }
    var videoPendingAction by remember { mutableStateOf<String?>(null) } // preview|send|discard, run on Finalize
    var videoPendingStart by remember { mutableStateOf(false) }
    var videoSendDuration by remember { mutableIntStateOf(0) }
    var videoSec by remember { mutableIntStateOf(0) }
    var vTrimStartFrac by remember { mutableFloatStateOf(0f) }
    var vTrimEndFrac by remember { mutableFloatStateOf(1f) }
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val requestCameraForVideo = rememberPermissionRequest(
        permissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
        deniedText = R.string.perm_camera_denied,
        isGranted = { AppPermissions.has(it, Manifest.permission.CAMERA) }
    ) { granted ->
        cameraGranted = granted
        if (granted) scope.launch { snackbar.showSnackbar(context.getString(R.string.record_hold_video_hint)) }
    }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    LaunchedEffect(Unit) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            runCatching { videoProvider = future.get() }
        }, ContextCompat.getMainExecutor(context))
    }

    // Bind the camera only while the hold overlay is on screen, so the
    // preview surface actually exists when frames start flowing to the recorder.
    LaunchedEffect(videoProvider, videoLensFacing, cameraGranted, videoState) {
        val provider = videoProvider ?: return@LaunchedEffect
        if (!cameraGranted || videoState == "idle") return@LaunchedEffect
        runCatching {
            provider.unbindAll()
            val recorder = Recorder.Builder().build()
            val capture = VideoCapture.withOutput(recorder)
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val selector = CameraSelector.Builder().requireLensFacing(videoLensFacing).build()
            provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            videoCapture = capture
        }
    }

    suspend fun uploadAndSendVideo(file: File, durationSec: Int): Boolean {
        return try {
            val att = if (chat?.type == "SECRET" && secretKey != null) {
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                vm.api.uploadAttachmentBytes(
                    SecretCrypto.encryptFile(secretKey!!, bytes), file.name, "video/mp4",
                    kind = "VIDEO_MESSAGE", durationSec = durationSec.coerceIn(1, 180)
                )
            } else {
                vm.api.uploadFile(file, kind = "VIDEO_MESSAGE", durationSec = durationSec.coerceIn(1, 180))
            }
            val nonce = if (chat?.type == "SECRET" && secretKey != null) {
                SecretCrypto.encryptText(secretKey!!, "").nonce
            } else null
            val msg = vm.api.sendMessage(chatId, null, listOf(att.id), null, nonce = nonce)
            messages = messages + msg
            markReadUpTo(msg.createdAt)
            true
        } catch (e: Exception) {
            snackbar.showSnackbar(apiErrorText(context, e))
            false
        }
    }

    fun startVideoRecordingInternal(): Boolean {
        val capture = videoCapture ?: return false
        return try {
            val dir = File(context.cacheDir, "video").apply { mkdirs() }
            val file = File(dir, "vmsg_${System.currentTimeMillis()}.mp4")
            val options = androidx.camera.video.FileOutputOptions.Builder(file).build()
            val prepared = capture.output.prepareRecording(context, options)
            val pending = if (hasMicPermission()) prepared.withAudioEnabled() else prepared
            videoRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    runCatching { videoRecording?.close() }
                    videoRecording = null
                    if (event.hasError()) {
                        scope.launch { snackbar.showSnackbar(event.error.toString()) }
                        videoFile?.delete()
                        videoFile = null
                        videoSec = 0
                        videoState = "idle"
                        videoPendingAction = null
                    } else {
                        when (videoPendingAction) {
                            "preview" -> videoState = "preview"
                            "discard" -> {
                                videoFile?.delete()
                                videoFile = null
                                videoSec = 0
                                videoState = "idle"
                            }
                            "send" -> {
                                val f = videoFile
                                val d = videoSendDuration
                                if (f != null) {
                                    scope.launch {
                                        uploadAndSendVideo(f, d)
                                        f.delete()
                                        videoFile = null
                                        videoSec = 0
                                        videoState = "idle"
                                        sending = false
                                    }
                                } else {
                                    videoState = "idle"
                                    sending = false
                                }
                            }
                            else -> { }
                        }
                        videoPendingAction = null
                    }
                }
            }
            videoFile = file
            videoSec = 0
            vTrimStartFrac = 0f
            vTrimEndFrac = 1f
            true
        } catch (e: Exception) {
            scope.launch { snackbar.showSnackbar(apiErrorText(context, e)) }
            false
        }
    }

    fun startVideoHold(): Boolean {
        if (!cameraGranted) {
            lastStartAskedPermission = true
            requestCameraForVideo()
            return false
        }
        lastStartAskedPermission = false
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        // Show the overlay first (its PreviewView provides the surface), bind
        // the camera, and start recording once the capture use-case is ready.
        videoState = "holding"
        videoSec = 0
        vTrimStartFrac = 0f
        vTrimEndFrac = 1f
        if (videoCapture != null) {
            return startVideoRecordingInternal()
        }
        videoPendingStart = true
        return true
    }

    LaunchedEffect(videoCapture) {
        if (videoPendingStart && videoCapture != null && videoState == "holding") {
            videoPendingStart = false
            startVideoRecordingInternal()
        }
    }

    fun stopVideoRecording() {
        // Intentionally no close() here: the Finalize callback closes the
        // recording and only then is the MP4 safe to preview/send.
        runCatching { videoRecording?.stop() }
    }

    fun discardVideoNote() {
        if (videoState == "preview" || videoRecording == null) {
            stopVideoRecording()
            videoFile?.delete()
            videoFile = null
            videoSec = 0
            videoState = "idle"
            videoPendingAction = null
        } else {
            videoPendingAction = "discard"
            stopVideoRecording()
        }
    }


    fun finishVideoSend() {
        val file = videoFile ?: return
        videoSendDuration = videoSec.coerceIn(1, 180)
        if (videoRecording == null) {
            sending = true
            scope.launch {
                uploadAndSendVideo(file, videoSendDuration)
                file.delete()
                videoFile = null
                videoSec = 0
                videoState = "idle"
                sending = false
            }
            return
        }
        sending = true
        videoPendingAction = "send"
        stopVideoRecording()
    }

    fun enterVideoPreview() {
        if (videoRecording == null) {
            videoState = "preview"
            return
        }
        videoPendingAction = "preview"
        stopVideoRecording()
    }

    fun sendVideoPreview() {
        val file = videoFile ?: return
        val totalMs = (videoSec * 1000).coerceAtLeast(1)
        val startMs = (vTrimStartFrac * totalMs).toLong()
        val endMs = (vTrimEndFrac * totalMs).toLong().coerceAtLeast(startMs + 1000)
        sending = true
        scope.launch {
            val sendFile = if (vTrimStartFrac <= 0f && vTrimEndFrac >= 1f) {
                file
            } else {
                withContext(Dispatchers.IO) {
                    val trimmed = File(context.cacheDir, "video/trim_${System.currentTimeMillis()}.mp4")
                    runCatching { cutMediaFile(file, startMs * 1000, endMs * 1000, trimmed) }
                        .getOrElse { file }
                }
            }
            val durationSec = ((endMs - startMs) / 1000).toInt().coerceIn(1, 180)
            uploadAndSendVideo(sendFile, durationSec)
            if (sendFile != file) sendFile.delete()
            file.delete()
            videoFile = null
            videoSec = 0
            videoState = "idle"
            sending = false
        }
    }

    fun onVideoHoldEnd(cancelled: Boolean, lockedZone: Boolean, heldMs: Long) {
        if (videoState != "holding" && videoState != "locked") return
        if (heldMs < 250 && videoSec < 1) {
            discardVideoNote()
            vm.setRecordMode("voice")
            scope.launch { snackbar.showSnackbar(context.getString(R.string.record_hold_voice_hint)) }
            return
        }
        when {
            cancelled -> discardVideoNote()
            videoState == "holding" && lockedZone -> videoState = "locked"
            videoState == "holding" -> {
                if (videoSec >= 1) finishVideoSend()
                else {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.record_too_short)) }
                    discardVideoNote()
                }
            }
        }
    }

    LaunchedEffect(videoState) {
        while (videoState == "holding" || videoState == "locked") {
            delay(1000)
            videoSec++
            if (videoSec >= 180) {
                if (videoState == "locked") enterVideoPreview() else finishVideoSend()
                break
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
        return try {
            val dir = File(context.cacheDir, "voice").apply { mkdirs() }
            val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION") MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioEncodingBitRate(64000)
            rec.setAudioSamplingRate(44100)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            recordingFile = file
            recordingSec = 0
            recorderPaused = false
            trimStartFrac = 0f
            trimEndFrac = 1f
            previewPlaying = false
            previewPosMs = 0
            recLevels = emptyList()
            recState = "holding"
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            true
        } catch (e: Exception) {
            scope.launch { snackbar.showSnackbar(apiErrorText(context, e)) }
            false
        }
    }

    fun discardVoiceRecording() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        previewPlaying = false
        recordingFile?.delete()
        recordingFile = null
        recordingSec = 0
        recorderPaused = false
        recLevels = emptyList()
        recState = "idle"
    }

    fun toggleVoicePause() {
        val rec = recorder ?: return
        try {
            if (recorderPaused) {
                rec.resume()
                recorderPaused = false
            } else {
                rec.pause()
                recorderPaused = true
            }
        } catch (e: Exception) {
            // Some devices/OEMs reject pause(); recording simply continues.
        }
    }

    suspend fun uploadAndSendVoice(file: File, durationSec: Int, levels: List<Float>): Boolean {
        return try {
            val att = if (chat?.type == "SECRET" && secretKey != null) {
                val (bytes, name, mime) = withContext(Dispatchers.IO) {
                    Triple(file.readBytes(), file.name, "audio/mp4")
                }
                vm.api.uploadAttachmentBytes(
                    SecretCrypto.encryptFile(secretKey!!, bytes), name, mime,
                    kind = "VOICE", durationSec = durationSec.coerceIn(1, 180)
                )
            } else {
                vm.api.uploadFile(
                    file, kind = "VOICE", durationSec = durationSec.coerceIn(1, 180),
                    waveform = WaveformCodec.encode(levels)
                )
            }
            val voiceNonce = if (chat?.type == "SECRET" && secretKey != null) {
                SecretCrypto.encryptText(secretKey!!, "").nonce
            } else null
            val msg = vm.api.sendMessage(chatId, null, listOf(att.id), null, nonce = voiceNonce)
            messages = messages + msg
            markReadUpTo(msg.createdAt)
            true
        } catch (e: Exception) {
            snackbar.showSnackbar(apiErrorText(context, e))
            false
        }
    }

    fun finishVoiceSend() {
        val file = recordingFile ?: return
        val durationSec = recordingSec.coerceIn(1, 180)
        val levels = recLevels
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        sending = true
        scope.launch {
            uploadAndSendVoice(file, durationSec, levels)
            file.delete()
            recordingFile = null
            recordingSec = 0
            recorderPaused = false
            recState = "idle"
            sending = false
        }
    }

    fun enterVoicePreview() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        recorderPaused = false
        previewPlaying = false
        previewPosMs = 0
        recState = "preview"
    }

    fun sendVoicePreview() {
        val file = recordingFile ?: return
        val totalMs = (recordingSec * 1000).coerceAtLeast(1)
        val startMs = (trimStartFrac * totalMs).toLong()
        val endMs = (trimEndFrac * totalMs).toLong().coerceAtLeast(startMs + 1000)
        sending = true
        scope.launch {
            val sendFile = if (trimStartFrac <= 0f && trimEndFrac >= 1f) {
                file
            } else {
                withContext(Dispatchers.IO) {
                    val trimmed = File(context.cacheDir, "voice/trim_${System.currentTimeMillis()}.m4a")
                    runCatching { cutMediaFile(file, startMs * 1000, endMs * 1000, trimmed) }
                        .getOrElse { file }
                }
            }
            val durationSec = ((endMs - startMs) / 1000).toInt().coerceIn(1, 180)
            uploadAndSendVoice(sendFile, durationSec, WaveformCodec.slice(recLevels, trimStartFrac, trimEndFrac))
            if (sendFile != file) sendFile.delete()
            file.delete()
            recordingFile = null
            recordingSec = 0
            recLevels = emptyList()
            recState = "idle"
            sending = false
        }
    }

    fun togglePreviewPlay() {
        val file = recordingFile ?: return
        val player = previewPlayer ?: MediaPlayer().apply {
            setDataSource(file.absolutePath)
            prepare()
            setOnCompletionListener {
                previewPlaying = false
                previewPosMs = 0
            }
        }.also { previewPlayer = it }
        if (previewPlaying) {
            player.pause()
            previewPlaying = false
        } else {
            val totalMs = (recordingSec * 1000).coerceAtLeast(1)
            val startMs = (trimStartFrac * totalMs).toInt()
            val endBound = (trimEndFrac * totalMs).toInt()
            if (player.currentPosition < startMs || player.currentPosition >= endBound) {
                player.seekTo(startMs)
            }
            player.start()
            previewPlaying = true
        }
    }

    fun onRecordHoldEnd(cancelled: Boolean, lockedZone: Boolean, heldMs: Long) {
        if (recState != "holding" && recState != "locked") return
        if (heldMs < 250 && recordingSec < 1) {
            // Short tap on the record button: toggle voice/video mode (spec 11.1).
            discardVoiceRecording()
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
            cancelled -> discardVoiceRecording()
            recState == "holding" && lockedZone -> recState = "locked"
            recState == "holding" -> {
                if (recordingSec >= 1) {
                    finishVoiceSend()
                } else {
                    scope.launch { snackbar.showSnackbar(context.getString(R.string.record_too_short)) }
                    discardVoiceRecording()
                }
            }
            // locked: releasing the finger keeps recording hands-free
        }
    }

    LaunchedEffect(recState, recorderPaused) {
        while (recState == "holding" || recState == "locked") {
            delay(1000)
            if (!recorderPaused) recordingSec++
            if (recordingSec >= 180) {
                enterVoicePreview()
                break
            }
        }
    }

    // Живая волна: опрос громкости микрофона; тишина первые ~1,5 с — подсказка про доступ.
    val isRecordingVoice = recState == "holding" || recState == "locked"
    LaunchedEffect(isRecordingVoice) {
        var silentSamples = 0
        var warned = false
        while (recState == "holding" || recState == "locked") {
            delay(80)
            if (recorderPaused) continue
            val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            val level = WaveformCodec.normalizeAmplitude(amp)
            recLevels = recLevels + level
            if (level <= 0f) silentSamples++ else silentSamples = -1_000_000
            if (!warned && silentSamples >= 20) {
                warned = true
                scope.launch { snackbar.showSnackbar(context.getString(R.string.record_mic_silent)) }
            }
        }
    }
    LaunchedEffect(holdLockedZone) {
        if (holdLockedZone) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }

    LaunchedEffect(previewPlaying) {
        while (previewPlaying) {
            delay(200)
            val player = previewPlayer ?: break
            val totalMs = (recordingSec * 1000).coerceAtLeast(1)
            val endBound = (trimEndFrac * totalMs).toInt()
            previewPosMs = player.currentPosition
            if (player.currentPosition >= endBound) {
                player.pause()
                player.seekTo((trimStartFrac * totalMs).toInt())
                previewPlaying = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try { recorder?.release() } catch (e: Exception) { }
            try { previewPlayer?.release() } catch (e: Exception) { }
            try { videoRecording?.close() } catch (e: Exception) { }
        }
    }

    androidx.activity.compose.BackHandler(enabled = panelOpen) {
        panelOpen = false
    }
    androidx.activity.compose.BackHandler(enabled = recState == "locked" || recState == "preview") {
        discardVoiceRecording()
    }
    androidx.activity.compose.BackHandler(enabled = videoState == "locked") {
        discardVideoNote()
    }

    val listState = rememberLazyListState()

    suspend fun loadInitial() {
        try {
            val chatInfo = runCatching { vm.api.chat(chatId) }.getOrNull()
            if (chatInfo != null) chat = chatInfo
            val raw = vm.api.history(chatId, limit = 50)
            // Channel comments share the history stream server-side: keep the
            // main timeline to top-level posts only.
            messages = raw.filter { it.parentMessageId == null }
            reachedStart = raw.size < 50
            markReadUpTo(messages.lastOrNull()?.createdAt)
            errorText = null
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(chatId) { loadInitial() }

    // SECRET (E2EE): learn peer identity keys from hellos, derive the session
    // key, and send our own hello once (its nonce carries our public key).
    LaunchedEffect(messages, chat?.type, secretSession) {
        val session = secretSession ?: return@LaunchedEffect
        if (chat?.type != "SECRET") return@LaunchedEffect
        session.learnFromMessages(chatId, messages)
        secretKey = session.sessionKey(chatId)
    }
    LaunchedEffect(chat?.type, loading, secretSession, selfId) {
        val session = secretSession ?: return@LaunchedEffect
        if (chat?.type != "SECRET" || loading) return@LaunchedEffect
        val myId = selfId ?: return@LaunchedEffect
        val helloSentHere = messages.any {
            it.senderId == myId && it.nonce?.startsWith("v1.hello.") == true
        }
        if (!helloSentHere && !session.isHelloSent(chatId)) {
            runCatching {
                val enc = SecretCrypto.encryptText(session.selfKey(chatId), "hello")
                val msg = vm.api.sendMessage(chatId, enc.bodyBase64, null, null, nonce = session.helloNonce())
                session.markHelloSent(chatId)
                messages = messages + msg
            }
        }
    }

    // Display list: decrypt SECRET bodies, hide hello handshake messages.
    val isSecretChat = chat?.type == "SECRET"
    val displayMessages = remember(messages, secretKey, isSecretChat) {
        if (isSecretChat && secretKey != null) {
            val key = secretKey!!
            messages.filter { it.nonce?.startsWith("v1.hello.") != true }
                .map { m ->
                    val plain = SecretCrypto.decryptText(key, m.nonce, m.body)
                    if (plain != null) m.copy(body = plain) else m
                }
        } else if (isSecretChat) {
            messages.filter { it.nonce?.startsWith("v1.hello.") != true }
        } else {
            messages
        }
    }

    val voiceOrder = remember(displayMessages) {
        displayMessages.flatMap { m -> m.attachments.filter { it.isAudio }.map { it.id } }
    }

    // SSE-driven refresh + polling fallback when SSE is down.
    LaunchedEffect(chatId) {
        SseHub.events.collect { event ->
            if (event is SseHub.SseEvent.Notification && event.payload.chatId == chatId) {
                val after = messages.lastOrNull()?.createdAt
                if (after != null) {
                    try {
                        val fresh = vm.api.history(chatId, after = after, limit = 50)
                            .filter { it.parentMessageId == null }
                        if (fresh.isNotEmpty()) {
                            val known = messages.map { it.id }.toSet()
                            messages = messages + fresh.filter { it.id !in known }
                            markReadUpTo(messages.lastOrNull()?.createdAt)
                            return@collect
                        }
                    } catch (e: Exception) { /* fall through to full reload */ }
                }
                loadInitial()
            }
        }
    }
    LaunchedEffect(chatId, sseState) {
        if (sseState == SseConnectionState.CONNECTED) return@LaunchedEffect
        while (true) {
            delay(20_000)
            if (sseState != SseConnectionState.CONNECTED) {
                val after = messages.lastOrNull()?.createdAt
                if (after != null) {
                    runCatching { vm.api.history(chatId, after = after, limit = 50) }
                        .onSuccess { fresh ->
                            val filtered = fresh.filter { it.parentMessageId == null }
                            if (filtered.isNotEmpty()) {
                                val known = messages.map { it.id }.toSet()
                                messages = messages + filtered.filter { it.id !in known }
                                markReadUpTo(messages.lastOrNull()?.createdAt)
                            }
                        }
                }
            }
        }
    }

    fun loadOlder() {
        if (loadingOlder || reachedStart || messages.isEmpty()) return
        val firstIso = messages.first().createdAt
        val anchorIndex = listState.firstVisibleItemIndex
        val anchorOffset = listState.firstVisibleItemScrollOffset
        loadingOlder = true
        scope.launch {
            try {
                val raw = vm.api.history(chatId, before = firstIso, limit = 50)
                val older = raw.filter { it.parentMessageId == null }
                if (raw.isEmpty() || older.isEmpty()) {
                    reachedStart = true
                } else {
                    messages = older.filter { it.id !in messages.map { m -> m.id }.toSet() } + messages
                    if (raw.size < 50) reachedStart = true
                    listState.scrollToItem(anchorIndex + older.size, anchorOffset)
                }
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingOlder = false
            }
        }
    }

    // Jump-to-message (from in-chat search): load older pages until found.
    LaunchedEffect(highlightMessageId, loading) {
        val target = highlightMessageId ?: return@LaunchedEffect
        if (loading) return@LaunchedEffect
        var attempts = 0
        while (attempts < 10) {
            val idx = displayMessages.indexOfFirst { it.id == target }
            if (idx >= 0) {
                highlightedMessageId = target
                listState.scrollToItem(idx)
                delay(3500)
                highlightedMessageId = null
                break
            }
            if (reachedStart) break
            attempts++
            loadOlder()
            delay(700)
        }
    }

    LaunchedEffect(listState) {
        androidx.compose.runtime.snapshotFlow {
            listState.firstVisibleItemIndex
        }.collect { idx ->
            if (idx <= 1 && messages.isNotEmpty()) loadOlder()
        }
    }

    // scroll to bottom on initial load and on new own messages
    var lastMessageCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(displayMessages.size) {
        if (displayMessages.isNotEmpty() && displayMessages.size != lastMessageCount) {
            val grew = displayMessages.size > lastMessageCount
            lastMessageCount = displayMessages.size
            val nearBottom = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index
                ?.let { it >= displayMessages.lastIndex - 2 } ?: true
            val ownLast = displayMessages.lastOrNull()?.senderId == selfId
            if (grew && (ownLast || nearBottom || lastMessageCount <= 50)) {
                listState.scrollToItem(displayMessages.lastIndex)
            }
        }
    }

    val photoLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            previewUris = uris
            previewIndex = 0
            previewCaption = androidx.compose.ui.text.input.TextFieldValue("")
        }
    }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            previewUris = uris
            previewIndex = 0
            previewCaption = androidx.compose.ui.text.input.TextFieldValue("")
        }
    }
    // Камера — первая ячейка галереи вложений: снимок в cache/camera через FileProvider.
    var cameraShotUri by remember { mutableStateOf<Uri?>(null) }
    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val shot = cameraShotUri
        if (ok && shot != null) {
            previewUris = listOf(shot)
            previewIndex = 0
            previewCaption = androidx.compose.ui.text.input.TextFieldValue("")
        }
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
        cameraGranted = granted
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

    /** Sends [bodyText] with [uris] (encrypting in SECRET chats). Returns success. */
    suspend fun sendNow(bodyText: String, rawUris: List<Uri>, compress: Boolean = true): Boolean {
        val secret = chat?.type == "SECRET"
        val key = secretKey
        if (secret && key == null) {
            snackbar.showSnackbar(context.getString(R.string.secret_wait_peer))
            return false
        }
        return try {
            val uris = if (compress) rawUris.map { MediaCompress.prepare(context, it) } else rawUris
            val ids = mutableListOf<String>()
            for (uri in uris) {
                val att = if (secret && key != null) {
                    val (bytes, name, mime) = withContext(Dispatchers.IO) { readUriParts(context, uri) }
                    vm.api.uploadAttachmentBytes(SecretCrypto.encryptFile(key, bytes), name, mime)
                } else {
                    vm.api.uploadAttachment(uri)
                }
                ids += att.id
            }
            val (sendBody, nonce) = when {
                secret && key != null && bodyText.isNotEmpty() -> {
                    val enc = SecretCrypto.encryptText(key, bodyText)
                    enc.bodyBase64 to enc.nonce
                }
                secret && key != null -> null to SecretCrypto.encryptText(key, "").nonce
                else -> bodyText.ifEmpty { null } to null
            }
            val msg = vm.api.sendMessage(chatId, sendBody, ids.ifEmpty { null }, null, nonce = nonce)
            messages = messages + msg
            markReadUpTo(msg.createdAt)
            true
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
            sending = false
        }
    }



    val chatInfo = chat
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
    val canPost = chatInfo?.canPost ?: true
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

    Scaffold(
        topBar = {
            TopAppBar(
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
                                        size = 40.dp, authenticated = false
                                    )
                                    else -> AvatarCircle(displayName = title, avatarUrl = null, size = 40.dp)
                                }
                            }
                            Column {
                                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (subtitle.isNotBlank()) {
                                    Text(
                                        subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (chatInfo.type == "DIRECT" && other?.online == true)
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
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {

            Box(Modifier.weight(1f)) {
                when {
                    loading -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    errorText != null && messages.isEmpty() -> {
                        Column(
                            Modifier.fillMaxSize().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(errorText!!, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { loading = true; scope.launch { loadInitial() } }) {
                                Text(stringResource(R.string.common_retry))
                            }
                        }
                    }
                    displayMessages.isEmpty() -> {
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
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = {
                                textState.setTextAndPlaceCursorAtEnd(context.getString(R.string.greet_text))
                            }) {
                                Text(stringResource(R.string.chat_greet_button))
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
                            if (loadingOlder) {
                                item(key = "loading_older") {
                                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                            itemsIndexed(displayMessages, key = { _, m -> m.id }) { index, message ->
                                val prevDay = if (index > 0) dayKeyOf(displayMessages[index - 1].createdAt) else null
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
                                MessageBubble(
                                    vm = vm,
                                    message = message,
                                    chat = chatInfo,
                                    selfId = selfId,
                                    secretKey = if (isSecretChat) secretKey else null,
                                    highlighted = highlightedMessageId == message.id,
                                    autoPlayVoiceId = autoPlayVoiceId,
                                    onVoiceFinished = { finishedId ->
                                        val idx = voiceOrder.indexOf(finishedId)
                                        if (idx >= 0 && idx < voiceOrder.lastIndex) {
                                            autoPlayVoiceId = voiceOrder[idx + 1]
                                        }
                                    },
                                    onVoiceUserPlay = { playedId -> autoPlayVoiceId = playedId },
                                    onOpenStickerPack = onOpenStickerPack,
                                    onLongClick = { menuFor = message },
                                    onImageClick = { previewImage = it },
                                    onComments = { onOpenComments(message.id, message.body) }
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
                                                        messages = messages + m
                                                        markReadUpTo(m.createdAt)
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
    if (videoState == "holding" || videoState == "locked" || videoState == "preview") {
            Column(
                Modifier.fillMaxSize().background(Color.Black).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        when (videoState) {
                            "preview" -> formatDurationRecording(videoSec)
                            else -> "● ${formatDurationRecording(videoSec)} / 3:00"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (videoState == "locked") {
                        IconButton(onClick = {
                            videoLensFacing = if (videoLensFacing == CameraSelector.LENS_FACING_FRONT) {
                                CameraSelector.LENS_FACING_BACK
                            } else {
                                CameraSelector.LENS_FACING_FRONT
                            }
                        }) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = stringResource(R.string.video_switch_camera), tint = Color.White)
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (videoState == "preview") {
                        val file = videoFile
                        if (file != null) {
                            var previewFailed by remember(file.absolutePath) { mutableStateOf(false) }
                            if (previewFailed) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Filled.Error, contentDescription = null,
                                        tint = Color.White, modifier = Modifier.size(48.dp)
                                    )
                                    Text(
                                        stringResource(R.string.video_play_error),
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            } else {
                                AndroidView(
                                    factory = { ctx ->
                                        android.widget.VideoView(ctx).apply {
                                            setVideoPath(file.absolutePath)
                                            setOnPreparedListener { it.start() }
                                            setOnCompletionListener { seekTo(0); start() }
                                            setOnErrorListener { _, _, _ -> previewFailed = true; true }
                                        }
                                    },
                                    modifier = Modifier.size(300.dp).clip(CircleShape)
                                )
                            }
                        }
                    } else {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.size(300.dp).clip(CircleShape).background(Color.DarkGray)
                        )
                    }
                }
                if (videoState == "holding") {
                    Text(
                        stringResource(if (holdCancelled) R.string.record_swipe_cancel else R.string.record_swipe_lock),
                        color = if (holdCancelled) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.8f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                if (videoState == "preview") {
                    RangeSlider(
                        value = vTrimStartFrac..vTrimEndFrac,
                        onValueChange = { range ->
                            vTrimStartFrac = range.start
                            vTrimEndFrac = range.endInclusive
                        },
                        valueRange = 0f..1f,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = { discardVideoNote() }) {
                            Text(stringResource(R.string.video_reshoot))
                        }
                        Button(onClick = { sendVideoPreview() }, enabled = !sending) {
                            if (sending) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White)
                            else {
                                Icon(Icons.Filled.Send, contentDescription = null)
                                Text(" " + stringResource(R.string.common_send))
                            }
                        }
                    }
                }
                if (videoState == "locked") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { discardVideoNote() }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice), tint = Color.White)
                        }
                        Button(onClick = { enterVideoPreview() }) {
                            Icon(Icons.Filled.Stop, contentDescription = null)
                            Text(" " + stringResource(R.string.video_record_stop))
                        }
                        IconButton(onClick = {
                            videoLensFacing = if (videoLensFacing == CameraSelector.LENS_FACING_FRONT) {
                                CameraSelector.LENS_FACING_BACK
                            } else {
                                CameraSelector.LENS_FACING_FRONT
                            }
                        }) {
                            Icon(Icons.Filled.Cameraswitch, contentDescription = stringResource(R.string.video_switch_camera), tint = Color.White)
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

            if (!canPost) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        stringResource(R.string.chat_readonly_channel),
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (recState == "locked") {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { confirmDiscardVoice = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice))
                        }
                        IconButton(onClick = { toggleVoicePause() }) {
                            Icon(
                                if (recorderPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = null
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!recorderPaused) RecordingDot(MaterialTheme.colorScheme.error)
                                Text(
                                    " " + formatDurationRecording(recordingSec) + if (recorderPaused) " ❚❚" else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            WaveformBars(
                                levels = recLevels,
                                alignEnd = true,
                                activeColor = MaterialTheme.colorScheme.error,
                                inactiveColor = if (recorderPaused) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                                else MaterialTheme.colorScheme.error,
                                progress = if (recorderPaused) 0f else 1f,
                                modifier = Modifier.fillMaxWidth().height(28.dp)
                            )
                        }
                        IconButton(onClick = {
                            if (recorderPaused) enterVoicePreview() else finishVoiceSend()
                        }, enabled = !sending) {
                            if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                            else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.chat_send_voice))
                        }
                    }
                }
            } else if (recState == "preview") {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { discardVoiceRecording() }) {
                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice))
                            }
                            IconButton(onClick = { togglePreviewPlay() }) {
                                Icon(
                                    if (previewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = null
                                )
                            }
                            TrimWaveform(
                                levels = recLevels,
                                startFrac = trimStartFrac,
                                endFrac = trimEndFrac,
                                onStartChange = { trimStartFrac = it },
                                onEndChange = { trimEndFrac = it },
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { sendVoicePreview() }, enabled = !sending) {
                                if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                                else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.chat_send_voice))
                            }
                        }
                        val totalMs = (recordingSec * 1000).coerceAtLeast(1)
                        Text(
                            formatDurationRecording(((trimEndFrac * totalMs).toInt() - (trimStartFrac * totalMs).toInt()) / 1000),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                if (recState == "holding") {
                    Surface(
                        color = if (holdCancelled) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RecordingDot(MaterialTheme.colorScheme.error)
                            Text(
                                " ${formatDurationRecording(recordingSec)} ",
                                style = MaterialTheme.typography.titleMedium
                            )
                            WaveformBars(
                                levels = recLevels,
                                alignEnd = true,
                                progress = 1f,
                                activeColor = MaterialTheme.colorScheme.error,
                                inactiveColor = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f).height(24.dp).padding(horizontal = 8.dp)
                            )
                            Text(
                                stringResource(
                                    if (holdCancelled) R.string.record_swipe_cancel else R.string.record_swipe_lock
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (holdCancelled) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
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
                    onMediaReceived = { received -> openPreviewFor(received) },
                    canSend = textState.text.isNotBlank() || pendingUris.isNotEmpty(),
                    sending = sending,
                    onSend = { sendText() },
                    recordButton = {
                        Box(
                            Modifier.size(48.dp)
                                .graphicsLayer(
                                    scaleX = if (recState == "holding") 1.35f else 1f,
                                    scaleY = if (recState == "holding") 1.35f else 1f
                                )
                                .pointerInput(recordMode) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            var downChange: androidx.compose.ui.input.pointer.PointerInputChange? = null
                                            while (downChange == null) {
                                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                                downChange = ev.changes.firstOrNull { it.changedToDown() }
                                            }
                                            val down = downChange!!
                                            val startPos = down.position
                                            val downTime = System.currentTimeMillis()
                                            val modeAtStart = recordMode
                                            var started = false
                                            if (modeAtStart == "voice") {
                                                started = startVoiceRecording()
                                            } else {
                                                started = startVideoHold()
                                            }
                                            var cancelled = false
                                            var locked = false
                                            var up = false
                                            while (!up) {
                                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                                val change = ev.changes.firstOrNull { it.id == down.id } ?: continue
                                                if (!change.pressed) {
                                                    up = true
                                                    break
                                                }
                                                val dx = change.position.x - startPos.x
                                                val dy = change.position.y - startPos.y
                                                cancelled = dx < -100.dp.toPx()
                                                locked = dy < -100.dp.toPx() && !cancelled
                                                holdCancelled = cancelled
                                                holdLockedZone = locked
                                                change.consume()
                                            }
                                            val heldMs = System.currentTimeMillis() - downTime
                                            holdCancelled = false
                                            holdLockedZone = false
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
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            // Смена иконки 🎤 ⇄ ⭕ анимирована, чтобы переключение режима было заметно (2.2).
                            androidx.compose.animation.Crossfade(targetState = recordMode, label = "record-mode") { mode ->
                                Icon(
                                    if (mode == "video") Icons.Filled.PhotoCamera else Icons.Filled.Mic,
                                    contentDescription = stringResource(
                                        if (mode == "video") R.string.record_hold_video_hint
                                        else R.string.chat_record_voice
                                    ),
                                    tint = when {
                                        holdCancelled -> MaterialTheme.colorScheme.error
                                        holdLockedZone -> MaterialTheme.colorScheme.primary
                                        recState == "holding" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                )
            }
            // Клавиатура появилась (тап в поле) — панель эмодзи/стикеров закрываем.
            val imeVisible = androidx.compose.foundation.layout.WindowInsets.ime
                .getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
            LaunchedEffect(imeVisible) { if (imeVisible && panelOpen) panelOpen = false }
            // Integrated emoji/sticker panel (spec section 10) + sticker suggestions (10.4)
            val currentText = textState.text.toString()
            val singleEmoji = remember(currentText) {
                val t = currentText.trim()
                if (t.isEmpty()) null else {
                    val it = java.text.BreakIterator.getCharacterInstance()
                    it.setText(t)
                    var count = 0
                    var first = -1
                    var pos = it.first()
                    while (pos != java.text.BreakIterator.DONE) {
                        if (first < 0) first = pos
                        count++
                        pos = it.next()
                        if (count > 1) break
                    }
                    if (count == 1 && first >= 0) {
                        val cp = t.codePointAt(first)
                        if (cp >= 0x2190) t else null
                    } else null
                }
            }
            var suggestStickers by remember { mutableStateOf<List<Pair<String, ru.spiritus.android.data.StickerResponse>>>(emptyList()) }
            LaunchedEffect(singleEmoji) {
                val emoji = singleEmoji
                if (emoji == null || isSecretChat) {
                    suggestStickers = emptyList()
                } else {
                    delay(350)
                    val found = mutableListOf<Pair<String, ru.spiritus.android.data.StickerResponse>>()
                    runCatching { vm.api.myStickerPacks() }.onSuccess { packs ->
                        for (pack in packs) {
                            runCatching { vm.api.stickerPackDetail(pack.id) }.onSuccess { detail ->
                                detail.stickers.filter { it.emoji == emoji }
                                    .forEach { found += pack.id to it }
                            }
                        }
                    }
                    suggestStickers = found.take(12)
                }
            }
            if (suggestStickers.isNotEmpty() && !panelOpen) {
                LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(suggestStickers, key = { it.second.id }) { (packId, sticker) ->
                        StickerPreviewThumb(
                            vm = vm, packId = packId, sticker = sticker,
                            modifier = Modifier.size(60.dp).clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    sending = true
                                    scope.launch {
                                        try {
                                            vm.settings.pushStickerRecent("$packId:${sticker.id}")
                                            val msg = vm.api.sendMessage(chatId, null, null, null, stickerId = sticker.id)
                                            messages = messages + msg
                                            markReadUpTo(msg.createdAt)
                                            textState.clearText()
                                        } catch (e: Exception) {
                                            snackbar.showSnackbar(apiErrorText(context, e))
                                        } finally {
                                            sending = false
                                        }
                                    }
                                }
                        )
                    }
                }
            }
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
                                val msg = vm.api.sendMessage(chatId, null, null, null, stickerId = stickerId)
                                messages = messages + msg
                                markReadUpTo(msg.createdAt)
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
                previewUris = uris
                previewIndex = 0
                previewCaption = androidx.compose.ui.text.input.TextFieldValue("")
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
                sending = true
                scope.launch {
                    val ok = sendNow(captionText, toSend, compressImages)
                    sending = false
                    if (ok) previewUris = null
                }
            }
        )
    }



    // message actions menu
    menuFor?.let { msg ->
        val isOwn = msg.senderId == selfId
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(formatFullDateTime(msg.createdAt, locale)) },
            text = {
                Column {
                    if (isOwn && !msg.deleted && chatInfo?.type != "SECRET") {
                        DialogRow(Icons.Filled.Edit, stringResource(R.string.common_edit)) {
                            menuFor = null
                            editingFor = msg
                            editText = msg.body ?: ""
                        }
                    }
                    if (isOwn && !msg.deleted) {
                        DialogRow(Icons.Filled.Delete, stringResource(R.string.common_delete)) {
                            menuFor = null
                            deleteFor = msg
                        }
                    }
                    if (!msg.deleted && chatInfo?.type != "SECRET" && msg.nonce == null) {
                        DialogRow(Icons.Filled.Forward, stringResource(R.string.chat_forward)) {
                            menuFor = null
                            onForward(msg.id)
                        }
                    }
                    if (isOwn && !msg.deleted && chatInfo?.type != "SELF") {
                        DialogRow(Icons.Filled.DoneAll, stringResource(R.string.read_receipts_title)) {
                            menuFor = null
                            receiptsFor = msg
                        }
                    }
                    if (!msg.body.isNullOrBlank()) {
                        DialogRow(Icons.Filled.Send, stringResource(R.string.chat_copy)) {
                            menuFor = null
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("message", msg.body))
                            scope.launch { snackbar.showSnackbar(context.getString(R.string.chat_copied)) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { menuFor = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    editingFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { editingFor = null },
            title = { Text(stringResource(R.string.common_edit)) },
            text = {
                OutlinedTextField(
                    value = editText, onValueChange = { editText = it },
                    placeholder = { Text(stringResource(R.string.chat_edit_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val newBody = editText.trim()
                        if (newBody.isNotEmpty()) {
                            scope.launch {
                                try {
                                    val updated = vm.api.editMessage(chatId, msg.id, newBody)
                                    messages = messages.map { if (it.id == msg.id) updated else it }
                                } catch (e: Exception) {
                                    snackbar.showSnackbar(apiErrorText(context, e))
                                }
                            }
                        }
                        editingFor = null
                    }
                ) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    deleteFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text(stringResource(R.string.common_delete)) },
            text = { Text(stringResource(R.string.chat_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val updated = vm.api.deleteMessage(chatId, msg.id)
                            messages = messages.map { if (it.id == msg.id) updated else it }
                        } catch (e: Exception) {
                            snackbar.showSnackbar(apiErrorText(context, e))
                        }
                    }
                    deleteFor = null
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    if (confirmDiscardVoice) {
        AlertDialog(
            onDismissRequest = { confirmDiscardVoice = false },
            title = { Text(stringResource(R.string.common_delete)) },
            text = { Text(stringResource(R.string.record_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscardVoice = false
                    discardVoiceRecording()
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardVoice = false }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    receiptsFor?.let { msg ->
        var receipts by remember(msg.id) { mutableStateOf<ru.spiritus.android.data.ReadReceiptsResponse?>(null) }
        var receiptsError by remember(msg.id) { mutableStateOf<String?>(null) }
        LaunchedEffect(msg.id) {
            try {
                receipts = vm.api.readReceipts(chatId, msg.id)
            } catch (e: Exception) {
                receiptsError = apiErrorText(context, e)
            }
        }
        AlertDialog(
            onDismissRequest = { receiptsFor = null },
            title = { Text(stringResource(R.string.read_receipts_title)) },
            text = {
                val r = receipts
                when {
                    r == null && receiptsError == null -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    receiptsError != null -> Text(receiptsError!!, color = MaterialTheme.colorScheme.error)
                    r != null -> Column(Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.read_by_section), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
                        if (r.readBy.isEmpty()) {
                            Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        for (u in r.readBy) {
                            ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt)
                        }
                        Text(
                            stringResource(R.string.read_not_section),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                        )
                        if (r.unreadBy.isEmpty()) {
                            Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        for (u in r.unreadBy) {
                            ReceiptRow(vm, u.userId, u.displayName ?: u.username ?: u.userId, u.avatarUrl, u.lastReadAt)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { receiptsFor = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    previewImage?.let { att ->
        val chatImages = remember(displayMessages) {
            displayMessages.flatMap { m -> m.attachments.filter { it.isImage && !it.isSticker } }
        }
        MediaViewer(
            vm = vm,
            images = chatImages,
            initial = att,
            secretKey = if (isSecretChat) secretKey else null,
            onDismiss = { previewImage = null },
            onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
        )
    }
}

private fun formatDurationRecording(sec: Int): String = formatDuration(sec)

@Composable
private fun ReceiptRow(vm: MainViewModel, userId: String, name: String, avatarUrl: String?, lastReadAt: String?) {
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
private fun FilterChipButton(label: String, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected, onClick = onClick, label = { Text(label) }
    )
}

@Composable
private fun DialogRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null)
        Text(label, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun MessageBubble(
    vm: MainViewModel,
    message: MessageResponse,
    chat: ChatResponse?,
    selfId: String?,
    secretKey: ByteArray? = null,
    highlighted: Boolean = false,
    autoPlayVoiceId: String? = null,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onOpenStickerPack: (String) -> Unit = {},
    onLongClick: () -> Unit,
    onImageClick: (AttachmentResponse) -> Unit,
    onComments: () -> Unit
) {
    val context = LocalContext.current
    val locale = rememberLocale()
    val isOwn = message.senderId == selfId
    val senderParticipant = chat?.participants?.firstOrNull { it.userId == message.senderId }
    val showName = chat != null && chat.type != "DIRECT" && chat.type != "SELF" && !isOwn && !message.deleted
    val bubbleColor = if (isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    val stickerOnly = !message.deleted && message.body.isNullOrBlank() &&
        (message.stickerId != null || message.attachments.any { it.isSticker })
    val videoNoteOnly = !message.deleted && message.body.isNullOrBlank() &&
        message.attachments.any { it.kind == "VIDEO_MESSAGE" }
    val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * 0.8f).dp

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth(),
            contentAlignment = if (isOwn) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Column(
                Modifier.widthIn(max = maxBubbleWidth),
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start
            ) {
                if (stickerOnly || videoNoteOnly) {
                    // Stickers render bare: no bubble surface/padding at all (spec 10.8) —
                    // only the sticker, then time/read state below.
                    Column {
                        if (!message.forwardedFromNickname.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.Forward, contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    " " + stringResource(R.string.chat_forwarded_from, message.forwardedFromNickname),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        val stickerAtt = message.attachments.firstOrNull { it.isSticker }
                        val videoAtt = message.attachments.firstOrNull { it.kind == "VIDEO_MESSAGE" }
                        if (videoAtt != null && stickerAtt == null) {
                            Box {
                                VideoBubble(vm = vm, att = videoAtt, secretKey = secretKey, onLongClick = onLongClick)
                                AttachmentActionsMenu(
                                    vm = vm, att = videoAtt, secretKey = secretKey,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                )
                            }
                        } else if (stickerAtt != null) {
                            Box {
                                StickerBubble(
                                    vm = vm, att = stickerAtt,
                                    onClick = { stickerAtt.stickerPackId?.let(onOpenStickerPack) },
                                    onLongClick = onLongClick
                                )
                                AttachmentActionsMenu(
                                    vm = vm, att = stickerAtt, secretKey = secretKey,
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(
                            topStart = 16.dp, topEnd = 16.dp,
                            bottomStart = if (isOwn) 16.dp else 4.dp,
                            bottomEnd = if (isOwn) 4.dp else 16.dp
                        ),
                        color = bubbleColor,
                        border = if (highlighted) androidx.compose.foundation.BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier.combinedClickable(onClick = {}, onLongClick = onLongClick)
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            if (!message.forwardedFromNickname.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Forward, contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        " " + stringResource(R.string.chat_forwarded_from, message.forwardedFromNickname),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (showName && senderParticipant != null) {
                                Text(
                                    senderParticipant.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = avatarColorFor(senderParticipant.userId),
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                            if (message.deleted) {
                                Text(
                                    stringResource(R.string.chat_deleted_message),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (message.stickerId != null || message.attachments.any { it.isSticker }) {
                                val stickerAtt = message.attachments.firstOrNull { it.isSticker }
                                if (stickerAtt != null) {
                                    StickerBubble(
                                        vm = vm, att = stickerAtt,
                                        onClick = { stickerAtt.stickerPackId?.let(onOpenStickerPack) }
                                    )
                                }
                                if (!message.body.isNullOrBlank()) {
                                    Text(message.body, style = MaterialTheme.typography.bodyLarge)
                                }
                            } else {
                                for (att in message.attachments) {
                                    AttachmentView(
                                        vm = vm, att = att, secretKey = secretKey,
                                        onLongClick = onLongClick,
                                        autoPlay = autoPlayVoiceId == att.id,
                                        onVoiceFinished = onVoiceFinished,
                                        onVoiceUserPlay = onVoiceUserPlay,
                                        onImageClick = onImageClick
                                    )
                                }
                                if (!message.body.isNullOrBlank()) {
                                    Text(message.body, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                // time + edited marker + read ticks live UNDER the bubble
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (message.editedAt != null && !message.deleted) {
                        Text(
                            stringResource(R.string.chat_edited) + " ",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        formatTimeOfDay(message.createdAt, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isOwn && !message.deleted && chat?.type != "SELF") {
                        val readAll = message.isReadByAll
                        val anyRead = message.readCount > 0
                        Icon(
                            if (anyRead) Icons.Filled.DoneAll else Icons.Filled.Done,
                            contentDescription = null,
                            modifier = Modifier.padding(start = 3.dp).size(16.dp),
                            tint = if (readAll) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (message.nonce != null && chat?.type == "SECRET") {
                        Icon(
                            Icons.Filled.Lock, contentDescription = null,
                            modifier = Modifier.padding(start = 3.dp).size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        if (chat?.type == "CHANNEL" && message.parentMessageId == null && !message.deleted) {
            TextButton(onClick = onComments) {
                Icon(Icons.Filled.Comment, contentDescription = null, modifier = Modifier.size(16.dp))
                Text(
                    " " + if (message.commentCount > 0) message.commentCount.toString()
                    else stringResource(R.string.chat_comments),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}


@Composable
fun AttachmentView(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {},
    autoPlay: Boolean = false,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onImageClick: (AttachmentResponse) -> Unit
) {
    Box {
        AttachmentViewInner(
            vm = vm, att = att, secretKey = secretKey, onLongClick = onLongClick,
            autoPlay = autoPlay, onVoiceFinished = onVoiceFinished,
            onVoiceUserPlay = onVoiceUserPlay, onImageClick = onImageClick
        )
        AttachmentActionsMenu(
            vm = vm, att = att, secretKey = secretKey,
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
        )
    }
}

@Composable
private fun AttachmentViewInner(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {},
    autoPlay: Boolean = false,
    onVoiceFinished: (String) -> Unit = {},
    onVoiceUserPlay: (String) -> Unit = {},
    onOpenStickerPack: (String) -> Unit = {},
    onImageClick: (AttachmentResponse) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    when {
        att.isImage -> {
            Box(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp))
                    .clickable { onImageClick(att) }
            ) {
                RemoteImage(
                    path = "/api/attachments/${att.id}/content",
                    modifier = Modifier,
                    authenticated = true,
                    transformBytes = secretKey?.let { key -> { data -> SecretCrypto.decryptFile(key, data) } },
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    fitWidth = true
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        att.isAudio -> {
            VoiceBubble(vm = vm, att = att, secretKey = secretKey, autoPlay = autoPlay, onFinished = onVoiceFinished, onUserPlay = onVoiceUserPlay)
            Spacer(Modifier.height(6.dp))
        }
        att.isVideo -> {
            VideoBubble(vm = vm, att = att, secretKey = secretKey, onLongClick = onLongClick)
            Spacer(Modifier.height(6.dp))
        }
        else -> {
            val icon = if (att.isVideo) Icons.Filled.Movie else Icons.Filled.InsertDriveFile
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.clickable {
                    scope.launch {
                        runCatching {
                            val downloaded = downloadPossiblyDecrypted(context, vm, att.id, att.fileName, secretKey)
                            openFile(context, downloaded, att.contentType)
                        }.onFailure { /* opening is best-effort */ }
                    }
                }
            ) {
                Row(
                    Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(att.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            formatFileSize(att.sizeBytes) + (att.durationSec?.let { " · ${formatDuration(it)}" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun openFile(context: Context, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime.ifBlank { "*/*" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, null)) }
}

@Composable
fun VoiceBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    autoPlay: Boolean = false,
    onFinished: (String) -> Unit = {},
    onUserPlay: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var player by remember(att.id) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(att.id) { mutableStateOf(false) }
    var loading by remember(att.id) { mutableStateOf(false) }
    var positionMs by remember(att.id) { mutableIntStateOf(0) }
    var durationMs by remember(att.id) { mutableIntStateOf(0) }
    var played by remember(att.id) { mutableStateOf(VoicePlayedStore.isPlayed(context, att.id)) }
    var speed by remember(att.id) { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()

    DisposableEffect(att.id) {
        onDispose {
            runCatching { player?.release() }
            player = null
        }
    }

    fun markPlayed() {
        if (!played) {
            VoicePlayedStore.mark(context, att.id)
            played = true
        }
    }

    fun startPlayback() {
        val existing = player
        if (existing != null) {
            runCatching { existing.playbackParams = android.media.PlaybackParams().setSpeed(speed) }
            existing.start()
            playing = true
            markPlayed()
            onUserPlay(att.id)
            return
        }
        loading = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.audio", secretKey)
                }
                val p = withContext(Dispatchers.IO) {
                    MediaPlayer().apply {
                        setDataSource(file.absolutePath)
                        prepare()
                    }
                }
                durationMs = p.duration
                p.setOnCompletionListener {
                    playing = false
                    positionMs = 0
                    runCatching { it.seekTo(0) }
                    onFinished(att.id)
                }
                player = p
                runCatching { p.playbackParams = android.media.PlaybackParams().setSpeed(speed) }
                p.start()
                playing = true
                markPlayed()
                onUserPlay(att.id)
            } catch (e: Exception) {
                // playback failed; keep UI quiet
            } finally {
                loading = false
            }
        }
    }

    fun pausePlayback() {
        runCatching { player?.pause() }
        playing = false
    }

    LaunchedEffect(autoPlay) {
        if (autoPlay && !playing && !loading) startPlayback()
    }

    LaunchedEffect(playing) {
        if (playing) {
            while (playing) {
                delay(300)
                runCatching {
                    val p = player ?: return@runCatching
                    positionMs = p.currentPosition
                    if (!p.isPlaying) playing = false
                }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!played) {
            Box(
                Modifier.size(8.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.width(6.dp))
        }
        IconButton(onClick = { if (playing) pausePlayback() else startPlayback() }) {
            when {
                loading -> CircularProgressIndicator(Modifier.size(24.dp))
                playing -> Icon(Icons.Filled.Pause, contentDescription = null)
                else -> Icon(Icons.Filled.PlayArrow, contentDescription = null)
            }
        }
        Column {
            val levels = remember(att.id, att.waveform) {
                WaveformCodec.decode(att.waveform) ?: WaveformCodec.placeholder(att.id)
            }
            WaveformBars(
                levels = levels,
                progress = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                activeColor = MaterialTheme.colorScheme.primary,
                inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.width(150.dp).height(26.dp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDuration((if (durationMs > 0) durationMs / 1000 else att.durationSec ?: 0).takeIf { it > 0 }),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    " ×" + if (speed == 1f) "1" else if (speed == 1.5f) "1.5" else "2",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable {
                        speed = when (speed) {
                            1f -> 1.5f
                            1.5f -> 2f
                            else -> 1f
                        }
                        runCatching {
                            player?.playbackParams = android.media.PlaybackParams().setSpeed(speed)
                        }
                    }.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

private object VoicePlayedStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences("voice_played", Context.MODE_PRIVATE)

    fun isPlayed(context: Context, id: String): Boolean =
        prefs(context).getStringSet("ids", emptySet())?.contains(id) == true

    fun mark(context: Context, id: String) {
        val p = prefs(context)
        val set = (p.getStringSet("ids", emptySet()) ?: emptySet()).toMutableSet()
        if (set.add(id)) p.edit().putStringSet("ids", set).apply()
    }
}

@Composable
private fun VideoBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray? = null,
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val isRound = att.kind == "VIDEO_MESSAGE"
    var filePath by remember(att.id) { mutableStateOf<String?>(null) }
    var playFailed by remember(att.id) { mutableStateOf(false) }
    var isPlayingUi by remember(att.id) { mutableStateOf(false) }
    var playerRef by remember(att.id) { mutableStateOf<MediaPlayer?>(null) }
    var videoRatio by remember(att.id) {
        mutableStateOf(AttachmentAspectStore.get(context, att.id))
    }

    LaunchedEffect(att.id) {
        val file = runCatching {
            withContext(Dispatchers.IO) {
                downloadPossiblyDecrypted(context, vm, att.id, "att_${att.id}.mp4", secretKey)
            }
        }.getOrNull()
        if (file != null && file.exists() && file.length() > 0) filePath = file.absolutePath
    }

    // Poster: first frame extracted once and cached on disk (instant, no black flash).
    val posterBitmap by produceState<android.graphics.Bitmap?>(null, att.id, filePath) {
        val path = filePath ?: return@produceState
        val frameFile = AttachmentCache.file(context, "videoframe_$att.id.jpg")
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (frameFile.exists() && frameFile.length() > 0) {
                    android.graphics.BitmapFactory.decodeFile(frameFile.absolutePath)
                } else {
                    val retriever = android.media.MediaMetadataRetriever()
                    retriever.setDataSource(path)
                    val frame = retriever.getFrameAtTime(0L, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    retriever.release()
                    if (frame != null) {
                        runCatching {
                            frameFile.outputStream().use { out ->
                                frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
                            }
                        }
                    }
                    frame
                }
            }.getOrNull()
        }
    }

    DisposableEffect(att.id) {
        onDispose {
            runCatching { playerRef?.release() }
            playerRef = null
        }
    }

    var lastToggleAtMs by remember(att.id) { mutableStateOf(0L) }
    fun togglePlay() {
        val now = System.currentTimeMillis()
        if (now - lastToggleAtMs < 350) return
        lastToggleAtMs = now
        val mp = playerRef
        if (mp == null) {
            isPlayingUi = !isPlayingUi
            return
        }
        if (mp.isPlaying) {
            mp.pause()
            isPlayingUi = false
        } else {
            mp.start()
            isPlayingUi = true
        }
    }

    Column {
        Box(
            modifier = if (isRound) {
                Modifier.size(190.dp).clip(RoundedCornerShape(24.dp))
            } else if (videoRatio != null) {
                Modifier.widthIn(max = (LocalConfiguration.current.screenWidthDp * 0.8f).dp)
                    .heightIn(max = 420.dp)
                    .aspectRatio(videoRatio!!)
                    .clip(RoundedCornerShape(12.dp))
            } else {
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))
            }.background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            val path = filePath
            if (playFailed && path != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.clickable {
                        openFile(context, File(path), att.contentType)
                    }
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Movie, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                att.fileName.ifBlank { stringResource(R.string.chat_attachment) },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1
                            )
                            Text(
                                stringResource(R.string.video_play_error),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            } else if (path != null) {
                posterBitmap?.let { poster ->
                    Image(
                        bitmap = poster.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                }
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.view.TextureView(ctx).apply {
                            layoutParams = android.view.ViewGroup.LayoutParams(
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                android.view.ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            isOpaque = false
                            setOnClickListener { togglePlay() }
                            setOnLongClickListener { onLongClick(); true }
                            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                    val mp = MediaPlayer()
                                    runCatching {
                                        mp.setDataSource(path)
                                        mp.setSurface(android.view.Surface(st))
                                        mp.prepareAsync()
                                    }.onFailure { playFailed = true }
                                    mp.setOnPreparedListener { media ->
                                        if (media.videoWidth > 0 && media.videoHeight > 0) {
                                            videoRatio = media.videoWidth.toFloat() / media.videoHeight.toFloat()
                                            AttachmentAspectStore.put(context, att.id, media.videoWidth, media.videoHeight)
                                            applyVideoTransform(this@apply, media.videoWidth, media.videoHeight, w, h, isRound)
                                        }
                                        playerRef = media
                                        media.setOnCompletionListener {
                                            isPlayingUi = false
                                            runCatching { it.seekTo(0) }
                                        }
                                        media.setOnErrorListener { _, _, _ -> playFailed = true; true }
                                        if (isPlayingUi) {
                                            media.start()
                                        } else {
                                            // Render the first frame as a poster while paused.
                                            media.start()
                                            media.pause()
                                        }
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                    playerRef?.let { media ->
                                        if (media.videoWidth > 0) {
                                            applyVideoTransform(this@apply, media.videoWidth, media.videoHeight, w, h, isRound)
                                        }
                                    }
                                }

                                override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                                    runCatching { playerRef?.release() }
                                    playerRef = null
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (!isPlayingUi) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.combinedClickable(onClick = { togglePlay() }, onLongClick = onLongClick)
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow, contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                CircularProgressIndicator(color = Color.White)
            }
        }
        if (att.durationSec != null) {
            Text(
                formatDuration(att.durationSec),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

private fun applyVideoTransform(view: android.view.TextureView, videoW: Int, videoH: Int, viewW: Int, viewH: Int, centerCrop: Boolean) {
    if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) return
    // TextureView already stretches the buffer to the view bounds; the
    // transform must supply only the RELATIVE factor vs that default stretch.
    val stretchX = viewW.toFloat() / videoW
    val stretchY = viewH.toFloat() / videoH
    val uniform = if (centerCrop) maxOf(stretchX, stretchY) else minOf(stretchX, stretchY)
    val fx = uniform / stretchX
    val fy = uniform / stretchY
    val matrix = android.graphics.Matrix().apply {
        setScale(fx, fy, viewW / 2f, viewH / 2f)
    }
    view.setTransform(matrix)
}


/** Saves an attachment (decrypted when needed) into the device gallery/downloads. */
private suspend fun saveAttachmentToDevice(
    context: android.content.Context,
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray?
): Boolean = withContext(Dispatchers.IO) {
    val file = runCatching {
        downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, secretKey)
    }.getOrNull() ?: return@withContext false
    if (!file.exists() || file.length() == 0L) return@withContext false
    val mime = att.contentType.ifBlank { "application/octet-stream" }
    val displayName = att.fileName.ifBlank { att.id }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val (relativePath, collection) = when {
            mime.startsWith("image/") -> "Pictures/Spiritus" to MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            mime.startsWith("video/") -> "Movies/Spiritus" to MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            mime.startsWith("audio/") -> "Music/Spiritus" to MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> "Download/Spiritus" to MediaStore.Downloads.EXTERNAL_CONTENT_URI
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values) ?: return@withContext false
        val copied = context.contentResolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
            true
        } ?: false
        if (!copied) return@withContext false
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        context.contentResolver.update(uri, values, null, null)
        true
    } else {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Spiritus")
            .apply { mkdirs() }
        val dest = File(dir, displayName)
        file.copyTo(dest, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mime), null)
        true
    }
}

/** ⋮ context menu on an attachment: download to device / open externally. */
@Composable
private fun AttachmentActionsMenu(
    vm: MainViewModel,
    att: AttachmentResponse,
    secretKey: ByteArray?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    Box(modifier) {
        Box(
            Modifier.size(30.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)
                .clickable(enabled = !busy) { open = true },
            contentAlignment = Alignment.Center
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Color.White)
            } else {
                Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.action_download)) },
                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                onClick = {
                    open = false
                    busy = true
                    scope.launch {
                        val ok = saveAttachmentToDevice(context, vm, att, secretKey)
                        busy = false
                        Toast.makeText(
                            context,
                            context.getString(if (ok) R.string.downloads_saved else R.string.downloads_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_open_file)) },
                leadingIcon = { Icon(Icons.Filled.OpenInNew, contentDescription = null) },
                onClick = {
                    open = false
                    scope.launch {
                        runCatching {
                            val f = downloadPossiblyDecrypted(context, vm, att.id, att.fileName.ifBlank { att.id }, secretKey)
                            openFile(context, f, att.contentType)
                        }
                    }
                }
            )
        }
    }
}

/** Downloads an attachment (cached in filesDir), decrypting it first when a SECRET session key is given. */
internal suspend fun downloadPossiblyDecrypted(
    context: android.content.Context,
    vm: MainViewModel,
    attachmentId: String,
    suggestedName: String,
    secretKey: ByteArray?
): File {
    val safeName = suggestedName.ifBlank { attachmentId }
    return withContext(Dispatchers.IO) {
        val encFile = AttachmentCache.obtain(context, "att_$attachmentId.enc") { dest ->
            vm.api.downloadAttachmentTo(attachmentId, dest)
        }
        if (secretKey == null) {
            encFile
        } else {
            val plain = AttachmentCache.file(context, "att_$attachmentId.plain")
            if (!plain.exists() || plain.length() == 0L) {
                val decrypted = SecretCrypto.decryptFile(secretKey, encFile.readBytes())
                if (decrypted != null) plain.writeBytes(decrypted) else encFile.copyTo(plain, overwrite = true)
            }
            plain
        }
    }
}

@Composable
private fun StickerBubble(
    vm: MainViewModel,
    att: AttachmentResponse,
    onClick: () -> Unit = {},
    onLongClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var filePath by remember(att.id) { mutableStateOf<String?>(null) }
    var failed by remember(att.id) { mutableStateOf(false) }

    LaunchedEffect(att.id) {
        val file = runCatching {
            withContext(Dispatchers.IO) {
                AttachmentCache.obtain(context, "sticker_${att.id}.webm") { dest ->
                    vm.api.downloadAttachmentTo(att.id, dest)
                }
            }
        }.getOrNull()
        if (file != null && file.exists() && file.length() > 0) filePath = file.absolutePath
    }

    if (failed) {
        Text(
            att.fileName.ifBlank { stringResource(R.string.chat_attachment) },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    Box(
        Modifier.size(170.dp).clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center
    ) {
        val path = filePath
        if (path != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { ctx ->
                    android.widget.VideoView(ctx).apply {
                        setVideoPath(path)
                        setOnPreparedListener { it.start() }
                        setOnCompletionListener { seekTo(0); start() }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun AttachPreviewDialog(
    uris: List<Uri>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    caption: androidx.compose.ui.text.input.TextFieldValue,
    onCaptionChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    compress: Boolean,
    onCompressChange: (Boolean) -> Unit,
    sending: Boolean,
    onDismiss: () -> Unit,
    onSend: () -> Unit
) {
    val context = LocalContext.current
    val safeIndex = index.coerceIn(0, (uris.size - 1).coerceAtLeast(0))
    val uri = uris.getOrNull(safeIndex) ?: return
    val mime = remember(uri) { context.contentResolver.getType(uri) ?: "" }
    val isVideo = mime.startsWith("video")

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).padding(16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_cancel), tint = Color.White)
                }
                Text(
                    "${safeIndex + 1} / ${uris.size}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
            }
            Box(
                Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                if (isVideo) {
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.widget.VideoView(ctx).apply {
                                setVideoURI(uri)
                                setOnPreparedListener { it.start() }
                                setOnCompletionListener { seekTo(0); start() }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (mime.startsWith("image")) {
                    val bitmapState by produceState<android.graphics.Bitmap?>(null, uri) {
                        value = withContext(Dispatchers.IO) {
                            decodeSampled({ context.contentResolver.openInputStream(uri) }, 1600)
                        }
                    }
                    val bmp = bitmapState
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(color = Color.White)
                    }
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Filled.InsertDriveFile, contentDescription = null,
                            tint = Color.White, modifier = Modifier.size(72.dp)
                        )
                        val name = remember(uri) {
                            runCatching { readUriParts(context, uri).second }.getOrDefault(uri.lastPathSegment ?: "")
                        }
                        Text(name, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (uris.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(uris, key = { _, u -> u.toString() }) { i, u ->
                        val thumb = rememberMediaThumbnail(u)
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color.DarkGray)
                                .then(
                                    if (i == safeIndex) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .clickable { onIndexChange(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            val bmp = thumb
                            if (bmp != null) {
                                Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                            } else {
                                Text("•", color = Color.White)
                            }
                        }
                    }
                }
            }
            val hasCompressible = remember(uris) {
                uris.any { MediaCompress.isCompressible(context.contentResolver.getType(it)) }
            }
            if (hasCompressible) {
                Row(
                    Modifier.fillMaxWidth().clickable { onCompressChange(!compress) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    androidx.compose.material3.Checkbox(checked = compress, onCheckedChange = onCompressChange)
                    Text(
                        stringResource(R.string.attach_compress),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = onCaptionChange,
                    placeholder = { Text(stringResource(R.string.chat_message_hint)) },
                    modifier = Modifier.weight(1f),
                    maxLines = 3
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onSend,
                    enabled = !sending,
                    shape = CircleShape,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                    modifier = Modifier.size(52.dp)
                ) {
                    if (sending) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White)
                    else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                }
            }
        }
    }
}

// ---------------- Comments screen ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsScreen(
    vm: MainViewModel,
    chatId: String,
    postId: String,
    postPreview: String?,
    onBack: () -> Unit,
    onOpenUser: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var chat by remember { mutableStateOf<ChatResponse?>(null) }
    var comments by remember { mutableStateOf<List<MessageResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var showEmojiPickerComments by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    var usingFallback by remember { mutableStateOf(false) }
    var commentsMenuFor by remember { mutableStateOf<MessageResponse?>(null) }
    var commentsEditingFor by remember { mutableStateOf<MessageResponse?>(null) }
    var commentsEditText by remember { mutableStateOf("") }
    var commentsDeleteFor by remember { mutableStateOf<MessageResponse?>(null) }

    suspend fun loadCommentsViaHistory() {
        // Fallback for servers where GET .../comments fails (HTTP 500):
        // comments are messages with parentMessageId == postId inside the
        // regular history stream, so extract them client-side.
        val collected = mutableListOf<MessageResponse>()
        var before: String? = null
        var pages = 0
        while (pages < 5) {
            val raw = vm.api.history(chatId, before = before, limit = 100)
            if (raw.isEmpty()) break
            collected += raw.filter { it.parentMessageId == postId }
            if (raw.size < 100) break
            before = raw.first().createdAt
            pages++
        }
        comments = collected.distinctBy { it.id }
            .sortedWith(compareBy<MessageResponse> { it.createdAt }.thenBy { it.id })
        nextCursor = null
        usingFallback = true
    }

    suspend fun loadHead() {
        try {
            chat = runCatching { vm.api.chat(chatId) }.getOrNull() ?: chat
            val page = vm.api.comments(chatId, postId, null, 50)
            comments = page.items
            nextCursor = page.nextCursor
            usingFallback = false
            errorText = null
        } catch (e: ru.spiritus.android.data.ApiException) {
            if (e.status in 500..599) {
                runCatching { loadCommentsViaHistory() }
                    .onSuccess { errorText = null }
                    .onFailure { errorText = apiErrorText(context, it) }
            } else {
                errorText = apiErrorText(context, e)
            }
        } catch (e: Exception) {
            errorText = apiErrorText(context, e)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { loadHead() }
    LaunchedEffect(Unit) {
        SseHub.events.collect { event ->
            if (event is SseHub.SseEvent.Notification && event.payload.chatId == chatId) {
                loadHead()
            }
        }
    }

    fun loadMore() {
        if (usingFallback) return
        val cursor = nextCursor ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val page = vm.api.comments(chatId, postId, cursor, 50)
                comments = (comments + page.items).distinctBy { it.id }
                nextCursor = page.nextCursor
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loadingMore = false
            }
        }
    }

    fun send() {
        val body = text.text.trim()
        if (body.isEmpty() || sending) return
        sending = true
        scope.launch {
            try {
                val msg = vm.api.sendMessage(chatId, body, null, postId)
                comments = comments + msg
                text = androidx.compose.ui.text.input.TextFieldValue("")
                listState.animateScrollToItem(comments.lastIndex)
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                sending = false
            }
        }
    }

    val canComment = chat?.let { it.canPost || it.canComment } ?: true

    if (showEmojiPickerComments) {
        EmojiPickerSheet(
            onDismiss = { showEmojiPickerComments = false },
            onPick = { emoji -> text = text.insertEmoji(emoji) }
        )
    }

    commentsMenuFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsMenuFor = null },
            title = { Text(formatFullDateTime(msg.createdAt, locale)) },
            text = {
                Column {
                    DialogRow(Icons.Filled.Edit, stringResource(R.string.common_edit)) {
                        commentsMenuFor = null
                        commentsEditingFor = msg
                        commentsEditText = msg.body ?: ""
                    }
                    DialogRow(Icons.Filled.Delete, stringResource(R.string.common_delete)) {
                        commentsMenuFor = null
                        commentsDeleteFor = msg
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { commentsMenuFor = null }) { Text(stringResource(R.string.common_close)) }
            }
        )
    }
    commentsEditingFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsEditingFor = null },
            title = { Text(stringResource(R.string.common_edit)) },
            text = {
                OutlinedTextField(
                    value = commentsEditText, onValueChange = { commentsEditText = it },
                    placeholder = { Text(stringResource(R.string.chat_edit_hint)) },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newBody = commentsEditText.trim()
                    if (newBody.isNotEmpty()) {
                        scope.launch {
                            try {
                                val updated = vm.api.editMessage(chatId, msg.id, newBody)
                                comments = comments.map { if (it.id == msg.id) updated else it }
                            } catch (e: Exception) {
                                errorText = apiErrorText(context, e)
                            }
                        }
                    }
                    commentsEditingFor = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { commentsEditingFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }
    commentsDeleteFor?.let { msg ->
        AlertDialog(
            onDismissRequest = { commentsDeleteFor = null },
            title = { Text(stringResource(R.string.common_delete)) },
            text = { Text(stringResource(R.string.chat_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val updated = vm.api.deleteMessage(chatId, msg.id)
                            comments = comments.map { if (it.id == msg.id) updated else it }
                        } catch (e: Exception) {
                            errorText = apiErrorText(context, e)
                        }
                    }
                    commentsDeleteFor = null
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { commentsDeleteFor = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_comments)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            if (!postPreview.isNullOrBlank()) {
                Card(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(postPreview, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    errorText != null && comments.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(errorText!!, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { loading = true; scope.launch { loadHead() } }) {
                            Text(stringResource(R.string.common_retry))
                        }
                    }
                    comments.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chat_no_comments), Modifier.fillMaxSize())
                    else -> {
                        val shouldLoadMore by androidx.compose.runtime.remember {
                            androidx.compose.runtime.derivedStateOf {
                                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                                last >= comments.lastIndex - 2
                            }
                        }
                        LaunchedEffect(shouldLoadMore) { if (shouldLoadMore) loadMore() }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            itemsIndexed(comments, key = { _, m -> m.id }) { _, message ->
                                MessageBubble(
                                    vm = vm, message = message, chat = chat, selfId = selfId,
                                    onLongClick = { if (message.senderId == selfId) commentsMenuFor = message },
                                    onImageClick = { },
                                    onComments = { }
                                )
                            }
                            if (loadingMore) {
                                item(key = "more") {
                                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator()
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!canComment) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        stringResource(R.string.chat_comments_disabled),
                        Modifier.fillMaxWidth().padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { showEmojiPickerComments = true }) {
                        Icon(Icons.Filled.EmojiEmotions, contentDescription = stringResource(R.string.emoji_picker))
                    }
                    OutlinedTextField(
                        value = text, onValueChange = { text = it },
                        placeholder = { Text(stringResource(R.string.chat_add_comment)) },
                        modifier = Modifier.weight(1f), maxLines = 4
                    )
                    IconButton(onClick = { send() }, enabled = text.text.isNotBlank() && !sending) {
                        if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                        else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.common_send))
                    }
                }
            }
        }
    }
}

// ---------------- Search in chat ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchInChatScreen(vm: MainViewModel, chatId: String, onBack: () -> Unit, onJump: (String) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = rememberLocale()
    // Filters (MEDIA/LINKS/DOCUMENTS) live here, in search — not in the timeline.
    var mode by remember(chatId) { mutableStateOf("TEXT") } // TEXT | MEDIA | LINKS | DOCUMENTS
    var query by remember { mutableStateOf("") }
    var results by remember(chatId) { mutableStateOf<List<MessageResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var endReached by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var typeLoading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var chat by remember { mutableStateOf<ChatResponse?>(null) }

    LaunchedEffect(Unit) {
        chat = runCatching { vm.api.chat(chatId) }.getOrNull()
    }

    var useFallback by remember { mutableStateOf(false) }
    val currentServerForSearch by vm.currentServer.collectAsState()
    val secretSessionSearch = remember(chatId, currentServerForSearch?.id, chat?.type) {
        if (chat?.type == "SECRET") {
            currentServerForSearch?.id?.let { ru.spiritus.android.core.SecretSession(vm.sessions, it) }
        } else null
    }
    LaunchedEffect(chat?.type) {
        if (chat?.type == "SECRET") useFallback = true
    }

    var fallbackBefore by remember { mutableStateOf<String?>(null) }
    var fallbackExhausted by remember { mutableStateOf(false) }

    fun doSearchFallback(append: Boolean, q: String) {
        scope.launch {
            try {
                val acc = if (append) results.toMutableList() else mutableListOf()
                var before: String? = if (append) fallbackBefore else null
                var pages = 0
                while (pages < 3) {
                    val raw0 = vm.api.history(chatId, before = before, limit = 100)
                    if (raw0.isEmpty()) { fallbackExhausted = true; break }
                    val session = secretSessionSearch
                    if (session != null) session.learnFromMessages(chatId, raw0)
                    val key = session?.sessionKey(chatId)
                    val raw = if (key != null) {
                        raw0.map { m ->
                            if (m.nonce != null) m.copy(body = SecretCrypto.decryptText(key, m.nonce, m.body) ?: m.body) else m
                        }
                    } else raw0
                    acc += raw.filter { it.body?.contains(q, ignoreCase = true) == true }
                    fallbackBefore = raw.first().createdAt
                    if (raw.size < 100) { fallbackExhausted = true; break }
                    before = raw.first().createdAt
                    pages++
                }
                results = acc.distinctBy { it.id }
                    .sortedWith(compareByDescending<MessageResponse> { it.createdAt }.thenByDescending { it.id })
                searched = true
                errorText = null
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                loading = false
            }
        }
    }

    fun doSearch(append: Boolean) {
        val q = query.trim()
        if (q.isEmpty() || loading) return
        loading = true
        if (useFallback) {
            doSearchFallback(append, q)
            return
        }
        scope.launch {
            try {
                val page = vm.api.searchMessages(chatId, q, if (append) nextCursor else null, 50)
                results = if (append) (results + page.items).distinctBy { it.id } else page.items
                nextCursor = page.nextCursor
                searched = true
                errorText = null
            } catch (e: ru.spiritus.android.data.ApiException) {
                if (e.status in 500..599) {
                    // Server search endpoint is broken (HTTP 500): fall back
                    // to client-side filtering over the history stream.
                    useFallback = true
                    fallbackBefore = null
                    fallbackExhausted = false
                    doSearchFallback(false, q)
                } else {
                    errorText = apiErrorText(context, e)
                    loading = false
                }
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
                loading = false
            }
        }
    }

    fun loadType(append: Boolean) {
        if (typeLoading || endReached && append) return
        typeLoading = true
        scope.launch {
            try {
                val before = if (append) results.lastOrNull()?.createdAt else null
                val items = vm.api.history(chatId, before = before, type = mode, limit = 50)
                results = if (append) (results + items).distinctBy { it.id } else items
                endReached = items.size < 50
                searched = true
                errorText = null
            } catch (e: Exception) {
                errorText = apiErrorText(context, e)
            } finally {
                typeLoading = false
            }
        }
    }

    LaunchedEffect(mode) {
        results = emptyList()
        nextCursor = null
        endReached = false
        searched = false
        errorText = null
        if (mode != "TEXT") loadType(false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_search_hint)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.FilterChip(
                    selected = mode == "TEXT", onClick = { mode = "TEXT" },
                    label = { Text(stringResource(R.string.common_search)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "MEDIA", onClick = { mode = "MEDIA" },
                    label = { Text(stringResource(R.string.chat_filter_media)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "LINKS", onClick = { mode = "LINKS" },
                    label = { Text(stringResource(R.string.chat_filter_links)) }
                )
                androidx.compose.material3.FilterChip(
                    selected = mode == "DOCUMENTS", onClick = { mode = "DOCUMENTS" },
                    label = { Text(stringResource(R.string.chat_filter_documents)) }
                )
            }
            if (mode == "TEXT") {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.chat_search_hint)) },
                        modifier = Modifier.weight(1f), singleLine = true
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { doSearch(false) }, enabled = query.isNotBlank() && !loading) {
                        Text(stringResource(R.string.common_search))
                    }
                }
            }
            val busyNow = loading || typeLoading
            when {
                busyNow && results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                errorText != null -> EmptyPlaceholder(errorText!!, Modifier.fillMaxSize())
                !searched -> EmptyPlaceholder(stringResource(R.string.chat_search_hint), Modifier.fillMaxSize())
                results.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chat_no_results), Modifier.fillMaxSize())
                else -> {
                    LazyColumn(Modifier.fillMaxSize()) {
                        itemsIndexed(results, key = { _, m -> m.id }) { _, msg ->
                            val sender = chat?.participants?.firstOrNull { it.userId == msg.senderId }
                            Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clickable { onJump(msg.id) }) {
                                Column(Modifier.padding(12.dp)) {
                                    if (sender != null) {
                                        Text(
                                            sender.displayName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = avatarColorFor(sender.userId)
                                        )
                                    }
                                    if (msg.deleted) {
                                        Text(
                                            stringResource(R.string.chat_deleted_message),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        for (att in msg.attachments) {
                                            Text(
                                                att.fileName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!msg.body.isNullOrBlank()) {
                                            Text(msg.body, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Text(
                                        formatFullDateTime(msg.createdAt, locale),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        val canMore = if (mode == "TEXT") {
                            if (useFallback) !fallbackExhausted else nextCursor != null
                        } else !endReached
                        if (canMore) {
                            item(key = "load_more") {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    Button(
                                        onClick = { if (mode == "TEXT") doSearch(true) else loadType(true) },
                                        enabled = !busyNow
                                    ) {
                                        if (busyNow) CircularProgressIndicator(Modifier.size(18.dp))
                                        else Text(stringResource(R.string.chat_filter_all))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Forward picker ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardPickerScreen(
    vm: MainViewModel,
    sourceMessageId: String,
    onBack: () -> Unit,
    onForwarded: (targetChatId: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selfUser by vm.selfUser.collectAsState()
    val selfId = selfUser?.id

    var chats by remember { mutableStateOf<List<ChatResponse>>(emptyList()) }
    var nextCursor by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var forwardingTo by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    suspend fun loadHead() {
        val page = vm.api.chats(null, 50)
        chats = page.items
        nextCursor = page.nextCursor
        loading = false
    }

    LaunchedEffect(Unit) {
        try { loadHead() } catch (e: Exception) { errorText = apiErrorText(context, e); loading = false }
    }

    fun forwardTo(chatId: String) {
        forwardingTo = chatId
        scope.launch {
            try {
                vm.api.forwardMessage(chatId, sourceMessageId)
                forwardingTo = null
                onForwarded(chatId)
            } catch (e: Exception) {
                forwardingTo = null
                errorText = apiErrorText(context, e)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_forward_to)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (errorText != null) {
                Text(errorText!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                chats.isEmpty() -> EmptyPlaceholder(stringResource(R.string.chats_empty), Modifier.fillMaxSize())
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(chats, key = { _, c -> c.id }) { _, chat ->
                        val title = if (chat.type == "SELF") context.getString(R.string.chat_saved_messages)
                        else chat.displayTitle(selfId)
                        Row(
                            Modifier.fillMaxWidth().clickable { forwardTo(chat.id) }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AvatarCircle(displayName = title.ifBlank { "?" }, avatarUrl = null, size = 44.dp)
                            Text(title, modifier = Modifier.padding(start = 14.dp).weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (forwardingTo == chat.id) CircularProgressIndicator(Modifier.size(20.dp))
                        }
                    }
                    if (nextCursor != null) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                TextButton(onClick = {
                                    val cursor = nextCursor ?: return@TextButton
                                    scope.launch {
                                        try {
                                            val page = vm.api.chats(cursor, 50)
                                            chats = (chats + page.items).distinctBy { it.id }
                                            nextCursor = page.nextCursor
                                        } catch (e: Exception) { errorText = apiErrorText(context, e) }
                                    }
                                }) { Text(stringResource(R.string.chat_filter_all)) }
                            }
                        }
                    }
                }
            }
        }
    }
}


private fun readUriParts(context: Context, uri: Uri): Triple<ByteArray, String, String> {
    var fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) fileName = c.getString(idx) ?: fileName
        }
    }
    val mime = context.contentResolver.getType(uri) ?: when (fileName.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "m4a", "aac" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
    val bytes = context.contentResolver.openInputStream(uri)?.readBytes() ?: ByteArray(0)
    return Triple(bytes, fileName, mime)
}


private fun cutMediaFile(source: File, startUs: Long, endUs: Long, dest: File): File {
    val extractor = android.media.MediaExtractor()
    val muxer = android.media.MediaMuxer(dest.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        extractor.setDataSource(source.absolutePath)
        val trackMap = mutableMapOf<Int, Int>()
        var haveVideo = false
        var haveAudio = false
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: continue
            when {
                mime.startsWith("video") && !haveVideo -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveVideo = true
                }
                mime.startsWith("audio") && !haveAudio -> {
                    trackMap[i] = muxer.addTrack(format)
                    haveAudio = true
                }
            }
        }
        if (trackMap.isEmpty()) return source
        muxer.start()
        for ((index, _) in trackMap) extractor.selectTrack(index)
        extractor.seekTo(startUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
        while (true) {
            val trackIndex = extractor.sampleTrackIndex
            if (trackIndex < 0) break
            val muxTrack = trackMap[trackIndex]
            if (muxTrack == null) {
                extractor.advance()
                continue
            }
            val ptsUs = extractor.sampleTime
            if (ptsUs > endUs) break
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            if (ptsUs >= startUs) {
                muxer.writeSampleData(muxTrack, buffer, android.media.MediaCodec.BufferInfo().apply {
                    offset = 0
                    this.size = size
                    presentationTimeUs = ptsUs - startUs
                    flags = if (extractor.sampleFlags and android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) {
                        android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
                    } else 0
                })
            }
            extractor.advance()
        }
        muxer.stop()
        return if (dest.exists() && dest.length() > 0) dest else source
    } catch (e: Exception) {
        return source
    } finally {
        runCatching { muxer.release() }
        runCatching { extractor.release() }
    }
}

@Composable
private fun TrimWaveform(
    levels: List<Float>,
    startFrac: Float,
    endFrac: Float,
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.height(44.dp).onSizeChangedCompat { widthPx = it.toFloat() }
    ) {
        WaveformBars(
            levels = levels.ifEmpty { WaveformCodec.placeholder("trim") },
            progress = 1f,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)
        )
        // dimmed regions outside the trim range
        Box(
            Modifier.align(Alignment.CenterStart)
                .width(with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth.value * startFrac).dp })
                .fillMaxHeightCompat()
                .background(Color.Black.copy(alpha = 0.4f))
        )
        Box(
            Modifier.align(Alignment.CenterEnd)
                .width(with(androidx.compose.ui.platform.LocalDensity.current) { (maxWidth.value * (1f - endFrac)).dp })
                .fillMaxHeightCompat()
                .background(Color.Black.copy(alpha = 0.4f))
        )
        // handles
        TrimHandle(
            frac = startFrac,
            containerPx = widthPx,
            onFrac = { onStartChange(it.coerceIn(0f, endFrac - 0.03f)) },
            modifier = Modifier.align(Alignment.CenterStart)
        )
        TrimHandle(
            frac = endFrac,
            containerPx = widthPx,
            onFrac = { onEndChange(it.coerceIn(startFrac + 0.03f, 1f)) },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

private fun Modifier.onSizeChangedCompat(block: (Int) -> Unit): Modifier =
    this.then(Modifier.onSizeChanged { block(it.width) })

private fun Modifier.fillMaxHeightCompat(): Modifier =
    this.then(Modifier.fillMaxHeight())

@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.TrimHandle(
    frac: Float,
    containerPx: Float,
    onFrac: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val handleWidthPx = with(density) { 18.dp.toPx() }
    val xPx = (frac * containerPx - handleWidthPx / 2f).coerceIn(0f, (containerPx - handleWidthPx).coerceAtLeast(0f))
    Box(
        modifier
            .offset { androidx.compose.ui.unit.IntOffset(xPx.toInt(), 0) }
            .width(18.dp)
            .fillMaxHeightCompat()
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.primary)
            .pointerInput(frac, containerPx) {
                detectHorizontalDragGestures { change, dragAmount ->
                    change.consume()
                    val newFrac = ((frac * containerPx) + dragAmount) / containerPx.coerceAtLeast(1f)
                    onFrac(newFrac)
                }
            }
    )
}
