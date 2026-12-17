package ru.spiritus.android.ui

// Разметка записи в чате: оверлей кружка, панели голосового, кнопка записи с жестами.
// Вынесено из ChatScreen (задача #3), поведение не менялось. Состояние — ChatRecorders.kt.

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import ru.spiritus.android.R

/** Оверлей кружка (#14): затемнение чата, круглое превью над полем ввода, таймер-обод, замок. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoNoteOverlay(video: VideoNoteRecorderState, holdCancelled: Boolean, sending: Boolean) {
    val previewing = video.state == "preview"
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val circleSize = minOf(280.dp, (screenWidthDp * 0.78f).dp)
    val file = video.file
    var previewPlayer by remember(file?.absolutePath) { mutableStateOf<android.media.MediaPlayer?>(null) }
    var previewFailed by remember(file?.absolutePath) { mutableStateOf(false) }
    var previewPosMs by remember(file?.absolutePath) { mutableLongStateOf(0L) }
    var previewDurationMs by remember(file?.absolutePath) {
        mutableLongStateOf((video.sec * 1000L).coerceAtLeast(1L))
    }
    var previewScrubbing by remember(file?.absolutePath) { mutableStateOf(false) }

    DisposableEffect(file?.absolutePath) {
        onDispose {
            runCatching { previewPlayer?.release() }
            previewPlayer = null
        }
    }

    // Позиция предпросмотра для перемотки: обновляется, пока экран предпросмотра открыт.
    LaunchedEffect(previewing, file?.absolutePath) {
        if (!previewing || file == null) return@LaunchedEffect
        while (true) {
            val p = previewPlayer
            if (p != null && !previewScrubbing) {
                runCatching {
                    previewPosMs = p.currentPosition.toLong()
                    val d = p.duration
                    if (d > 0) previewDurationMs = d.toLong()
                }
            }
            delay(100)
        }
    }

    // Полноэкранный оверлей: затемнение и перехват всех касаний, чтобы фоном (лента, поле
    // ввода, шапка) нельзя было пользоваться во время записи/предпросмотра кружка.
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Final)
                        ev.changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        // Круг и таймер — сверху, под шапкой с отступом (как раскрытый кружок при проигрывании).
        Column(
            Modifier.fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 72.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                if (previewing) formatDurationRecording(video.sec) else "● ${formatDurationRecording(video.sec)} / 3:00",
                color = if (previewing) Color.White else Color.Red,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.size(8.dp))
            Box(Modifier.size(circleSize + 20.dp), contentAlignment = Alignment.Center) {
                if (previewing) {
                    if (file != null) {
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
                            // TextureView (а не VideoView/SurfaceView): SurfaceView не режется
                            // Compose-клипом, и превью кружка превращалось в овал.
                            AndroidView(
                                factory = { ctx ->
                                    android.view.TextureView(ctx).apply {
                                        isOpaque = false
                                        outlineProvider = object : android.view.ViewOutlineProvider() {
                                            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) {
                                                outline.setOval(0, 0, view.width, view.height)
                                            }
                                        }
                                        clipToOutline = true
                                        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                                            private var mp: android.media.MediaPlayer? = null
                                            override fun onSurfaceTextureAvailable(
                                                st: android.graphics.SurfaceTexture, w: Int, h: Int
                                            ) {
                                                val player = android.media.MediaPlayer()
                                                mp = player
                                                runCatching {
                                                    player.setDataSource(file.absolutePath)
                                                    player.setSurface(android.view.Surface(st))
                                                    player.isLooping = true
                                                    player.prepare()
                                                    val d = player.duration
                                                    if (d > 0) previewDurationMs = d.toLong()
                                                    if (player.videoWidth > 0 && player.videoHeight > 0) {
                                                        applyVideoTransform(
                                                            this@apply, player.videoWidth, player.videoHeight,
                                                            w, h, centerCrop = true
                                                        )
                                                    }
                                                    previewPlayer = player
                                                    player.start()
                                                }.onFailure { previewFailed = true }
                                            }
                                            override fun onSurfaceTextureSizeChanged(
                                                st: android.graphics.SurfaceTexture, w: Int, h: Int
                                            ) {
                                                mp?.let { player ->
                                                    if (player.videoWidth > 0) {
                                                        applyVideoTransform(
                                                            this@apply, player.videoWidth, player.videoHeight,
                                                            w, h, centerCrop = true
                                                        )
                                                    }
                                                }
                                            }
                                            override fun onSurfaceTextureDestroyed(
                                                st: android.graphics.SurfaceTexture
                                            ): Boolean {
                                                if (previewPlayer === mp) previewPlayer = null
                                                runCatching { mp?.release() }
                                                mp = null
                                                return true
                                            }
                                            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
                                        }
                                    }
                                },
                                modifier = Modifier.size(circleSize)
                            )
                        }
                    }
                } else {
                    AndroidView(
                        factory = { video.previewView },
                        modifier = Modifier.size(circleSize).clip(CircleShape).background(Color.DarkGray)
                    )
                    // Таймер-обод вокруг круга: заполняется к лимиту 3 минуты.
                    CircularProgressIndicator(
                        progress = { (video.sec / 180f).coerceIn(0f, 1f) },
                        modifier = Modifier.size(circleSize + 20.dp),
                        color = Color.Red,
                        strokeWidth = 4.dp
                    )
                }
            }
            if (video.state == "holding") {
                Spacer(Modifier.size(8.dp))
                Text(
                    stringResource(if (holdCancelled) R.string.record_swipe_cancel else R.string.record_swipe_lock),
                    color = if (holdCancelled) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (previewing) {
                // Рабочая перемотка предпросмотра: драг двигает позицию MediaPlayer.
                val totalMs = previewDurationMs.coerceAtLeast(1L)
                Slider(
                    value = previewPosMs.coerceIn(0L, totalMs).toFloat(),
                    onValueChange = { v ->
                        previewScrubbing = true
                        previewPosMs = v.toLong()
                        runCatching { previewPlayer?.seekTo(v.toInt()) }
                    },
                    onValueChangeFinished = { previewScrubbing = false },
                    valueRange = 0f..totalMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.width(circleSize).padding(top = 8.dp)
                )
                Text(
                    "${formatDurationRecording((previewPosMs / 1000).toInt())} / " +
                        formatDurationRecording((totalMs / 1000).toInt()),
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // Кнопки управления — на прежнем месте, внизу экрана.
        Column(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (previewing) {
                RangeSlider(
                    value = video.trimStart..video.trimEnd,
                    onValueChange = { range ->
                        val oldStart = video.trimStart
                        val oldEnd = video.trimEnd
                        video.trimStart = range.start
                        video.trimEnd = range.endInclusive
                        val p = previewPlayer
                        if (p != null) {
                            val total = previewDurationMs.coerceAtLeast(1L)
                            if (range.start != oldStart) p.seekTo((range.start * total).toInt())
                            else if (range.endInclusive != oldEnd) p.seekTo((range.endInclusive * total).toInt())
                        }
                    },
                    valueRange = 0f..1f,
                    // Белая гамма вместо цвета темы: на тёмном оверлее жёлтая полоска выглядела инородно.
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp)
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(onClick = { video.reshoot() }) {
                        Text(stringResource(R.string.video_reshoot))
                    }
                    Button(onClick = { video.sendPreview() }, enabled = !sending) {
                        if (sending) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White)
                        else {
                            Icon(Icons.Filled.Send, contentDescription = null)
                            Text(" " + stringResource(R.string.common_send))
                        }
                    }
                }
            }
            if (video.state == "locked") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { video.discard() }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice), tint = Color.White)
                    }
                    Button(onClick = { video.enterPreview() }) {
                        Icon(Icons.Filled.Stop, contentDescription = null)
                        Text(" " + stringResource(R.string.video_record_stop))
                    }
                    IconButton(onClick = { video.switchCamera() }) {
                        Icon(Icons.Filled.Cameraswitch, contentDescription = stringResource(R.string.video_switch_camera), tint = Color.White)
                    }
                }
            }
        }
    }
}

/** Голосовое «на замке»: пауза, живая волна, отправка или предпрослушивание. */
@Composable
internal fun VoiceLockedPanel(voice: VoiceRecorderState, sending: Boolean, onAskDiscard: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onAskDiscard) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice))
            }
            IconButton(onClick = { voice.togglePause() }) {
                Icon(
                    if (voice.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = null
                )
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!voice.paused) RecordingDot(MaterialTheme.colorScheme.error)
                    Text(
                        " " + formatDurationRecording(voice.sec) + if (voice.paused) " ❚❚" else "",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                WaveformBars(
                    levels = voice.levels,
                    alignEnd = true,
                    activeColor = MaterialTheme.colorScheme.error,
                    inactiveColor = if (voice.paused) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    else MaterialTheme.colorScheme.error,
                    progress = if (voice.paused) 0f else 1f,
                    modifier = Modifier.fillMaxWidth().height(28.dp)
                )
            }
            IconButton(onClick = {
                if (voice.paused) voice.enterPreview() else voice.finishSend()
            }, enabled = !sending) {
                if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.chat_send_voice))
            }
        }
    }
}

/** Предпрослушивание голосового с обрезкой. */
@Composable
internal fun VoicePreviewPanel(voice: VoiceRecorderState, sending: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { voice.discard() }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.chat_cancel_voice))
                }
                IconButton(onClick = { voice.togglePreviewPlay() }) {
                    Icon(
                        if (voice.previewPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null
                    )
                }
                TrimWaveform(
                    levels = voice.levels,
                    startFrac = voice.trimStart,
                    endFrac = voice.trimEnd,
                    onStartChange = { voice.trimStart = it },
                    onEndChange = { voice.trimEnd = it },
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { voice.sendPreview() }, enabled = !sending) {
                    if (sending) CircularProgressIndicator(Modifier.size(24.dp))
                    else Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.chat_send_voice))
                }
            }
            val totalMs = (voice.sec * 1000).coerceAtLeast(1)
            Text(
                formatDurationRecording(((voice.trimEnd * totalMs).toInt() - (voice.trimStart * totalMs).toInt()) / 1000),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Полоска над полем ввода, пока палец держит кнопку записи голосового. */
@Composable
internal fun VoiceHoldingBanner(voice: VoiceRecorderState, holdCancelled: Boolean) {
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
                " ${formatDurationRecording(voice.sec)} ",
                style = MaterialTheme.typography.titleMedium
            )
            WaveformBars(
                levels = voice.levels,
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

/**
 * Кнопка записи: короткий тап — смена голос ⇄ кружок (решает вызывающий в [onEnd]),
 * удержание — запись, свайп влево — отмена, вверх — замок.
 */
@Composable
internal fun RecordButton(
    recordMode: String,
    holding: Boolean,
    holdCancelled: Boolean,
    holdLockedZone: Boolean,
    onHoldZones: (cancelled: Boolean, locked: Boolean) -> Unit,
    onStart: (mode: String) -> Boolean,
    onEnd: (mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long) -> Unit,
) {
    val onStartState = rememberUpdatedState(onStart)
    val onEndState = rememberUpdatedState(onEnd)
    val onHoldZonesState = rememberUpdatedState(onHoldZones)
    Box(
        Modifier.size(48.dp)
            .graphicsLayer(
                scaleX = if (holding) 1.35f else 1f,
                scaleY = if (holding) 1.35f else 1f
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
                        val started = onStartState.value(modeAtStart)
                        var cancelled = false
                        var locked = false
                        var released = false
                        try {
                            while (!released) {
                                val ev = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                val change = ev.changes.firstOrNull { it.id == down.id } ?: continue
                                if (!change.pressed) {
                                    released = true
                                    break
                                }
                                val dx = change.position.x - startPos.x
                                val dy = change.position.y - startPos.y
                                cancelled = dx < -100.dp.toPx()
                                locked = dy < -100.dp.toPx() && !cancelled
                                onHoldZonesState.value(cancelled, locked)
                                change.consume()
                            }
                        } finally {
                            // Гарантированное завершение жеста (в т.ч. при отмене корутины):
                            // иначе запись остаётся висеть. Потерянный жест считаем отменой.
                            val heldMs = System.currentTimeMillis() - downTime
                            onHoldZonesState.value(false, false)
                            onEndState.value(modeAtStart, started, cancelled || !released, locked, heldMs)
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
                    holding -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
