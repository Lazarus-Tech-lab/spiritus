package ru.spiritus.android.ui.chat

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.kit.Reactive
import ru.spiritus.android.ui.kit.effect

// Состояние и логика записи голосовых и кружков в чате.
// Вынесено из ChatScreen (задача #3), поведение не менялось: экран отвечает только за
// разрешения, жесты кнопки записи и отправку готового файла (колбэк onSend).

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.R
import java.io.File

/** Кружок (видеосообщение): потолок записи; голосовое без лимита по времени. */
private const val MAX_VIDEO_NOTE_SEC = 180

/** Голосовое: удержание → (замок) → предпрослушивание с обрезкой → отправка. */
class VoiceRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val message: (String) -> Unit,
) : Reactive() {

    /** Эффекты записи (аналог rememberVoiceRecorder); живут, пока жив [scope]. */
    fun attachEffects() {
        effect(scope, { state to paused }) { runTimer() }
        effect(scope, { isRecording }) { sampleLevels() }
        effect(scope, { previewPlaying }) { trackPreview() }
    }
    var recorder by state<MediaRecorder?>(null); private set
    /** #350: канал Bluetooth-гарнитуры на время записи. */
    private var micRoute: ru.spiritus.android.core.MicSource.Route? = null
    var file by state<File?>(null); private set
    var sec by state(0); private set
    var state by state("idle") // idle|holding|locked|preview
    var paused by state(false); private set
    var trimStart by state(0f)
    var trimEnd by state(1f)
    var previewPlayer by state<MediaPlayer?>(null); private set
    var previewPlaying by state(false); private set
    var previewPosMs by state(0); private set
    /** Уровни громкости записи (0..1, раз в ~80 мс) — живая волна и `waveform` вложения. */
    var levels by state<List<Float>>(emptyList()); private set

    /** Загрузка и отправка готового файла; возвращает успех. Задаётся экраном. */
    var onSend: suspend (file: File, durationSec: Int, levels: List<Float>) -> Boolean = { _, _, _ -> false }
    var setSending: (Boolean) -> Unit = {}

    // #75: аудиофокус запрашивается только в момент реального предпрослушивания записи.
    private val audioFocus by lazy { MediaAudioFocus(context, AudioAttributes.CONTENT_TYPE_SPEECH) { runCatching { previewPlayer?.pause() }; previewPlaying = false } }

    val isRecording: Boolean get() = state == "holding" || state == "locked"

    /** Старт записи; разрешение на микрофон проверяет вызывающий. */
    fun start(): Boolean = try {
        val dir = File(context.cacheDir, "voice").apply { mkdirs() }
        val out = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        // #350: микрофон телефона или гарнитуры — по настройке (Bluetooth — через канал связи).
        micRoute?.release()
        micRoute = ru.spiritus.android.core.MicSource.configure(context, rec)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        rec.setAudioEncodingBitRate(64000)
        rec.setAudioSamplingRate(44100)
        rec.setOutputFile(out.absolutePath)
        rec.prepare()
        rec.start()
        recorder = rec
        file = out
        sec = 0
        paused = false
        trimStart = 0f
        trimEnd = 1f
        previewPlaying = false
        previewPosMs = 0
        levels = emptyList()
        state = "holding"
        true
    } catch (e: Exception) {
        scope.launch { message(apiErrorText(context, e)) }
        false
    }

    fun discard() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        micRoute?.release(); micRoute = null // #350
        audioFocus.abandon()
        runCatching { previewPlayer?.release() }
        previewPlayer = null
        previewPlaying = false
        file?.delete()
        file = null
        sec = 0
        paused = false
        levels = emptyList()
        state = "idle"
    }

    fun togglePause() {
        val rec = recorder ?: return
        try {
            if (paused) {
                rec.resume()
                paused = false
            } else {
                rec.pause()
                paused = true
            }
        } catch (e: Exception) {
            // Some devices/OEMs reject pause(); recording simply continues.
        }
    }

    fun finishSend() {
        val f = file ?: return
        val durationSec = sec.coerceAtLeast(1)
        val lv = levels
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        micRoute?.release(); micRoute = null // #350
        setSending(true)
        scope.launch {
            onSend(f, durationSec, lv)
            f.delete()
            file = null
            sec = 0
            paused = false
            state = "idle"
            setSending(false)
        }
    }

    fun enterPreview() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        micRoute?.release(); micRoute = null // #350
        paused = false
        previewPlaying = false
        previewPosMs = 0
        state = "preview"
    }

    fun sendPreview() {
        val f = file ?: return
        val totalMs = (sec * 1000).coerceAtLeast(1)
        val startMs = (trimStart * totalMs).toLong()
        val endMs = (trimEnd * totalMs).toLong().coerceAtLeast(startMs + 1000)
        setSending(true)
        scope.launch {
            val sendFile = if (trimStart <= 0f && trimEnd >= 1f) {
                f
            } else {
                withContext(Dispatchers.IO) {
                    val trimmed = File(context.cacheDir, "voice/trim_${System.currentTimeMillis()}.m4a")
                    runCatching { cutMediaFile(f, startMs * 1000, endMs * 1000, trimmed) }
                        .getOrElse { f }
                }
            }
            val durationSec = ((endMs - startMs) / 1000).toInt().coerceAtLeast(1)
            onSend(sendFile, durationSec, WaveformCodec.slice(levels, trimStart, trimEnd))
            if (sendFile != f) sendFile.delete()
            f.delete()
            file = null
            sec = 0
            levels = emptyList()
            state = "idle"
            setSending(false)
        }
    }

    fun togglePreviewPlay() {
        val f = file ?: return
        val player = previewPlayer ?: MediaPlayer().apply {
            setAudioAttributes(audioFocus.audioAttributes())
            setDataSource(f.absolutePath)
            prepare()
            setOnCompletionListener {
                audioFocus.abandon()
                previewPlaying = false
                previewPosMs = 0
            }
        }.also { previewPlayer = it }
        if (previewPlaying) {
            player.pause()
            audioFocus.abandon()
            previewPlaying = false
        } else {
            val totalMs = (sec * 1000).coerceAtLeast(1)
            val startMs = (trimStart * totalMs).toInt()
            val endBound = (trimEnd * totalMs).toInt()
            if (player.currentPosition < startMs || player.currentPosition >= endBound) {
                player.seekTo(startMs)
            }
            // #75: фокус запрашиваем только перед реальным стартом предпрослушивания.
            if (!audioFocus.request()) return
            player.start()
            previewPlaying = true
        }
    }

    suspend fun runTimer() {
        // Голосовое без лимита по времени: запись не обрывается по таймеру.
        while (isRecording) {
            delay(1000)
            if (!paused) sec++
        }
    }

    /** Живая волна: опрос громкости микрофона; тишина первые ~1,5 с — подсказка про доступ. */
    suspend fun sampleLevels() {
        var silentSamples = 0
        var warned = false
        while (isRecording) {
            delay(80)
            if (paused) continue
            val amp = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            val level = WaveformCodec.normalizeAmplitude(amp)
            levels = levels + level
            if (level <= 0f) silentSamples++ else silentSamples = -1_000_000
            if (!warned && silentSamples >= 20) {
                warned = true
                scope.launch { message(context.getString(R.string.record_mic_silent)) }
            }
        }
    }

    suspend fun trackPreview() {
        while (previewPlaying) {
            delay(200)
            val player = previewPlayer ?: break
            val totalMs = (sec * 1000).coerceAtLeast(1)
            val endBound = (trimEnd * totalMs).toInt()
            previewPosMs = player.currentPosition
            if (player.currentPosition >= endBound) {
                player.pause()
                audioFocus.abandon() // #75: дошли до конца вырезки — воспроизведение закончилось, фокус освобождаем
                player.seekTo((trimStart * totalMs).toInt())
                previewPlaying = false
            }
        }
    }

    fun release() {
        audioFocus.abandon()
        try { recorder?.release() } catch (e: Exception) { }
        micRoute?.release(); micRoute = null
        try { previewPlayer?.release() } catch (e: Exception) { }
    }
}


/** Кружок: удержание → (замок) → предпросмотр с обрезкой → отправка; камера CameraX. */
@androidx.annotation.OptIn(androidx.camera.video.ExperimentalPersistentRecording::class)
class VideoNoteRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val message: (String) -> Unit,
) : Reactive() {

    /** Эффекты кружка (аналог rememberVideoNoteRecorder): камера, отложенный старт, таймер. */
    fun attachEffects(lifecycleOwner: androidx.lifecycle.LifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({ runCatching { provider = future.get() } }, ContextCompat.getMainExecutor(context))
        // Камеру биндим только на входе в сессию записи и на выходе из неё (holding → locked не пересоздаёт VideoCapture).
        effect(scope, { listOf(provider, lensFacing, cameraGranted, state == "holding" || state == "locked") }) { bindCamera(lifecycleOwner) }
        effect(scope, { capture }) {
            if (pendingStart && capture != null && (state == "holding" || state == "locked")) {
                pendingStart = false
                startRecordingInternal()
            }
        }
        effect(scope, { state }) { runTimer() }
    }
    var state by state("idle") // idle|holding|locked|preview
    var lensFacing by state(CameraSelector.LENS_FACING_FRONT)
    var provider by state<ProcessCameraProvider?>(null); internal set
    var capture by state<VideoCapture<Recorder>?>(null); internal set
    private var camera: androidx.camera.core.Camera? = null
    private var zoomRatio = 1f
    var recording by state<Recording?>(null); private set
    var file by state<File?>(null); private set
    private var pendingAction by state<String?>(null) // preview|send|discard|reshoot, run on Finalize
    var pendingStart by state(false)
    private var sendDuration by state(0)
    var sec by state(0); private set
    var trimStart by state(0f)
    var trimEnd by state(1f)
    var cameraGranted by state(
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    )
    val previewView: PreviewView = PreviewView(context).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        scaleType = PreviewView.ScaleType.FILL_CENTER
    }

    var onSend: suspend (file: File, durationSec: Int) -> Boolean = { _, _ -> false }
    var setSending: (Boolean) -> Unit = {}

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun resetIdle() {
        file = null
        sec = 0
        state = "idle"
    }

    fun startRecordingInternal(): Boolean {
        val cap = capture ?: return false
        return try {
            val dir = File(context.cacheDir, "video").apply { mkdirs() }
            val out = File(dir, "vmsg_${System.currentTimeMillis()}.mp4")
            val options = androidx.camera.video.FileOutputOptions.Builder(out).build()
            // #176: persistent-запись переживает отвязку VideoCapture, поэтому камеру можно
            // сменить прямо во время записи — запись не прерывается и не теряется.
            val prepared = cap.output.prepareRecording(context, options).asPersistentRecording()
            val pending = if (hasMicPermission()) prepared.withAudioEnabled() else prepared
            recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    runCatching { recording?.close() }
                    recording = null
                    if (event.hasError()) {
                        scope.launch { message(event.error.toString()) }
                        file?.delete()
                        resetIdle()
                        pendingAction = null
                    } else {
                        when (pendingAction) {
                            "preview" -> state = "preview"
                            "discard" -> {
                                file?.delete()
                                resetIdle()
                            }
                            "reshoot" -> {
                                // «Пересъёмка»: старый файл удаляем и сразу пишем новый круг,
                                // оверлей не закрываем.
                                file?.delete()
                                file = null
                                sec = 0
                                trimStart = 0f
                                trimEnd = 1f
                                state = "locked"
                                pendingStart = true
                            }
                            "send" -> {
                                val f = file
                                val d = sendDuration
                                // Состояние сбрасываем ДО загрузки: иначе зависшая отправка
                                // держит оверлей и таймер, и новый жест не может начаться.
                                file = null
                                resetIdle()
                                if (f != null) {
                                    setSending(true)
                                    scope.launch {
                                        onSend(f, d)
                                        f.delete()
                                        setSending(false)
                                    }
                                } else {
                                    setSending(false)
                                }
                            }
                            else -> { }
                        }
                        pendingAction = null
                    }
                }
            }
            file = out
            sec = 0
            trimStart = 0f
            trimEnd = 1f
            true
        } catch (e: Exception) {
            scope.launch { message(apiErrorText(context, e)) }
            false
        }
    }

    /** Старт удержания; разрешение на камеру проверяет вызывающий. */
    fun startHold(): Boolean {
        // Второй DOWN поверх активной записи (потерянный UP, авто-повтор) не должен
        // перезаписывать recording и осиротевший MediaRecorder (#14).
        if (state != "idle") return false
        // Show the overlay first (its PreviewView provides the surface), bind
        // the camera, and start recording once the capture use-case is ready.
        state = "holding"
        sec = 0
        trimStart = 0f
        trimEnd = 1f
        if (capture != null) {
            return startRecordingInternal()
        }
        pendingStart = true
        return true
    }

    fun stopRecording() {
        // Intentionally no close() here: the Finalize callback closes the
        // recording and only then is the MP4 safe to preview/send.
        runCatching { recording?.stop() }
    }

    fun discard() {
        if (state == "preview" || recording == null) {
            stopRecording()
            file?.delete()
            resetIdle()
            pendingAction = null
        } else {
            pendingAction = "discard"
            stopRecording()
        }
    }

    /** Сменить камеру; во время записи — переключить её без остановки записи. */
    fun switchCamera() {
        val next = if (lensFacing == CameraSelector.LENS_FACING_FRONT) CameraSelector.LENS_FACING_BACK
        else CameraSelector.LENS_FACING_FRONT
        // Во время записи просто перепривязываем камеру: bindCamera переиспользует тот же
        // VideoCapture, а persistent-запись продолжается (на стыке возможен короткий стоп-кадр).
        lensFacing = next
    }

    /** «Пересъёмка»: удалить записанное и сразу начать новую запись, не закрывая оверлей. */
    fun reshoot() {
        if (state != "preview") return
        if (recording != null) {
            pendingAction = "reshoot"
            stopRecording()
        } else {
            file?.delete()
            file = null
            sec = 0
            trimStart = 0f
            trimEnd = 1f
            state = "locked"
            pendingStart = true
        }
    }

    fun finishSend() {
        val f = file ?: return
        sendDuration = sec.coerceIn(1, MAX_VIDEO_NOTE_SEC)
        if (recording == null) {
            setSending(true)
            resetIdle() // #452: оверлей не держим на время загрузки
            scope.launch {
                onSend(f, sendDuration)
                f.delete()
                setSending(false)
            }
            return
        }
        setSending(true)
        pendingAction = "send"
        stopRecording()
    }

    fun enterPreview() {
        if (recording == null) {
            state = "preview"
            return
        }
        pendingAction = "preview"
        stopRecording()
    }

    fun sendPreview() {
        val f = file ?: return
        val totalMs = (sec * 1000).coerceAtLeast(1)
        val startMs = (trimStart * totalMs).toLong()
        val endMs = (trimEnd * totalMs).toLong().coerceAtLeast(startMs + 1000)
        setSending(true)
        scope.launch {
            val sendFile = if (trimStart <= 0f && trimEnd >= 1f) {
                f
            } else {
                withContext(Dispatchers.IO) {
                    val trimmed = File(context.cacheDir, "video/trim_${System.currentTimeMillis()}.mp4")
                    runCatching { cutMediaFile(f, startMs * 1000, endMs * 1000, trimmed) }
                        .getOrElse { f }
                }
            }
            val durationSec = ((endMs - startMs) / 1000).toInt().coerceIn(1, MAX_VIDEO_NOTE_SEC)
            // #452: оверлей закрываем сразу, не дожидаясь загрузки (как в ветке «send» по Finalize).
            resetIdle()
            onSend(sendFile, durationSec)
            if (sendFile != f) sendFile.delete()
            f.delete()
            setSending(false)
        }
    }

    // Bind the camera only while the record overlay needs a live preview, so
    // the surface actually exists when frames start flowing to the recorder.
    // When the overlay closes (idle/preview) unbind: otherwise CameraX keeps
    // the camera open for the whole Activity lifetime and the system
    // "camera in use" indicator never turns off (issue #46).
    fun bindCamera(lifecycleOwner: LifecycleOwner) {
        val p = provider ?: return
        if (!cameraGranted || state == "idle" || state == "preview") {
            unbindCamera()
            return
        }
        runCatching {
            p.unbindAll()
            // Кружок не должен весить десятки мегабайт: ограничиваем качество (SD),
            // иначе 12 с уходят в 28 МБ и сервер режет загрузку по лимиту.
            // Идёт запись (смена камеры, #176) — переиспользуем тот же VideoCapture, иначе
            // persistent-запись потеряет свой источник.
            val existing = capture
            val cap = if (recording != null && existing != null) {
                existing
            } else {
                val recorder = Recorder.Builder()
                    .setQualitySelector(
                        QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
                    )
                    .build()
                VideoCapture.withOutput(recorder)
            }
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            camera = p.bindToLifecycle(lifecycleOwner, selector, preview, cap)
            zoomRatio = 1f
            capture = cap
        }
    }

    /** Pinch-zoom при записи (#177): множитель жеста применяем к текущему зуму камеры. */
    fun pinchZoom(factor: Float) {
        val cam = camera ?: return
        val info = cam.cameraInfo.zoomState.value ?: return
        val target = (zoomRatio * factor).coerceIn(info.minZoomRatio, info.maxZoomRatio)
        zoomRatio = target
        cam.cameraControl.setZoomRatio(target)
    }

    fun unbindCamera() {
        camera = null
        capture = null
        runCatching { provider?.unbindAll() }
    }

    suspend fun runTimer() {
        while (state == "holding" || state == "locked") {
            delay(1000)
            sec++
            if (sec >= MAX_VIDEO_NOTE_SEC) {
                if (state == "locked") enterPreview() else finishSend()
                break
            }
        }
    }

    fun release() {
        try { recording?.close() } catch (e: Exception) { }
        unbindCamera()
    }
}

