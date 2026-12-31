package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.drawable.Animatable
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.AutoDownloadConfig
import ru.spiritus.android.core.MediaAudioFocus
import ru.spiritus.android.core.MediaKind
import ru.spiritus.android.core.NetworkInfo
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.downloads.FileDownloads
import ru.spiritus.android.core.imageGridRows
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.ui.AttachmentAspectStore
import ru.spiritus.android.ui.AttachmentCache
import ru.spiritus.android.ui.BitmapCache
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.VoicePlayedStore
import ru.spiritus.android.ui.WaveformCodec
import ru.spiritus.android.ui.applyVideoTransform
import ru.spiritus.android.ui.decodeAnimatedSticker
import ru.spiritus.android.ui.decodeStickerBitmap
import ru.spiritus.android.ui.downloadPossiblyDecrypted
import ru.spiritus.android.ui.formatDuration
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.isAttachmentCached
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.loadRemote
import ru.spiritus.android.ui.openFile
import ru.spiritus.android.ui.stickerCacheKey
import ru.spiritus.android.ui.stickerFileIsAnimated
import ru.spiritus.android.ui.stickerFileIsImage
import java.io.File
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Общее для медиа в пузыре: доступ к сети, корутины экрана, ключ SECRET и действия. */
class BubbleEnv(
    private val vmRef: MainViewModel?,
    val scope: CoroutineScope,
    val onLongClick: (View) -> Unit,
    val onImageClick: (AttachmentResponse) -> Unit,
    val onOpenStickerPack: (String) -> Unit,
) {
    /** null — только в снимках UI (тестах), где медиа не грузятся. */
    val vm: MainViewModel get() = vmRef!!
    val vmOrNull: MainViewModel? get() = vmRef
    var secretKey: ByteArray? = null
    /** #692: features.bots; в снимках UI (без VM) задаётся вручную. */
    var botsForTest: Boolean = false
    val botsOn: Boolean get() = vmRef?.botsEnabled?.value ?: botsForTest
    val autoDownload: AutoDownloadConfig get() = autoConfig
    var autoConfig: AutoDownloadConfig = AutoDownloadConfig.DEFAULT
    /** #265: открыть обычное видео на весь экран (путь к скачанному файлу); null — играть в ленте. */
    var onOpenVideo: ((String) -> Unit)? = null
}

private fun View.roundClip(radius: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            if (radius < 0) outline.setOval(0, 0, view.width, view.height)
            else outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }
    clipToOutline = true
}

// ---------- Сетка фото (#163) и одиночное фото ----------

/** Одно фото или сетка 2+ фото; пропорции одиночного берутся из кэша, чтобы пузырь не прыгал. */
@SuppressLint("ViewConstructor")
class ImageGridView(context: Context, private val env: BubbleEnv) : ViewGroup(context) {
    private var images: List<AttachmentResponse> = emptyList()
    private val cells = ArrayList<ImageView>()
    private val gap = 2.dp
    private var maxWidth = 0
    private var key = ""

    /** «+N» на последней плитке (свёрнуто) или «Свернуть» внизу (развёрнуто, #587). */
    private val more = android.widget.TextView(context).apply {
        gravity = android.view.Gravity.CENTER
        setTextColor(0xFFFFFFFF.toInt())
        setBackgroundColor(0x99000000.toInt())
        setOnClickListener { toggle() }
        setOnLongClickListener { env.onLongClick(it); true }
    }

    init { addView(more) }

    private val expanded get() = key in expandedKeys
    private val shown get() = if (images.size > MAX_COLLAPSED && !expanded) MAX_COLLAPSED else images.size

    private fun toggle() {
        if (!expanded) expandedKeys += key else expandedKeys -= key
        updateMore()
        requestLayout()
    }

    private fun updateMore() {
        cells.forEachIndexed { i, v -> v.visibility = if (i < shown) View.VISIBLE else View.GONE }
        when {
            images.size <= MAX_COLLAPSED -> more.visibility = View.GONE
            expanded -> { more.visibility = View.VISIBLE; more.text = context.getString(R.string.chat_media_collapse); more.textSize = 14f }
            else -> { more.visibility = View.VISIBLE; more.text = context.getString(R.string.chat_media_more, images.size - MAX_COLLAPSED); more.textSize = 22f }
        }
    }

    fun bind(list: List<AttachmentResponse>, maxW: Int) {
        images = list
        maxWidth = maxW
        key = list.firstOrNull()?.id.orEmpty()
        while (cells.size < list.size) cells += ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(withAlpha(Theme.palette.muted, 0.15f))
            addView(this, childCount - 1)
        }
        cells.forEachIndexed { i, v ->
            if (i < list.size) {
                val att = list[i]
                v.loadRemote(env.scope, "/api/attachments/${att.id}/content?variant=thumb", true,
                    env.secretKey?.let { key -> { data: ByteArray -> SecretCrypto.decryptFile(key, data) } }, maxSide = 720) { bmp ->
                    if (bmp != null && list.size == 1) requestLayout()
                }
                v.setOnClickListener { env.onImageClick(att) }
                v.setOnLongClickListener { env.onLongClick(it); true }
                v.contentDescription = context.getString(R.string.chat_preview_photo)
            }
        }
        updateMore()
        roundClip(12f.dp)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = minOf(MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: maxWidth, maxWidth.takeIf { it > 0 } ?: Int.MAX_VALUE)
        if (images.size == 1) {
            val att = images[0]
            val aspect = AttachmentAspectStore.get(context, att.id) ?: (4f / 3f)
            val h = (w / aspect).toInt().coerceIn(80.dp, 420.dp)
            cells[0].measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            setMeasuredDimension(w, h)
            return
        }
        var total = 0
        var idx = 0
        for (n in imageGridRows(shown)) {
            val rowH = if (n == 1) (w * 0.6f).toInt() else (w - gap * (n - 1)) / n
            val cw = (w - gap * (n - 1)) / n
            repeat(n) { cells[idx++].measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(rowH, MeasureSpec.EXACTLY)) }
            total += rowH + gap
        }
        var h = (total - gap).coerceAtLeast(0)
        if (more.visibility == View.VISIBLE) {
            if (expanded) {
                more.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(36.dp, MeasureSpec.EXACTLY))
                h += gap + 36.dp
            } else {
                val c = cells[shown - 1]
                more.measure(MeasureSpec.makeMeasureSpec(c.measuredWidth, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(c.measuredHeight, MeasureSpec.EXACTLY))
            }
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (images.size == 1) { cells[0].layout(0, 0, cells[0].measuredWidth, cells[0].measuredHeight); return }
        var y = 0
        var idx = 0
        for (n in imageGridRows(shown)) {
            var x = 0
            var rowH = 0
            repeat(n) {
                val c = cells[idx++]
                c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
                x += c.measuredWidth + gap
                rowH = c.measuredHeight
            }
            y += rowH + gap
        }
        if (more.visibility == View.VISIBLE) {
            if (expanded) more.layout(0, y, more.measuredWidth, y + more.measuredHeight)
            else cells[shown - 1].let { more.layout(it.left, it.top, it.right, it.bottom) }
        }
    }

    companion object {
        const val MAX_COLLAPSED = 10
        /** Развёрнутые сетки (по id первого вложения): переживают переиспользование View. */
        private val expandedKeys = HashSet<String>()
    }
}

// ---------- Голосовое ----------

/** Волна голосового (#136): тап — перемотка в точку, протяжка — живая перемотка. */
class WaveformView(context: Context) : View(context) {
    var levels: List<Float> = emptyList(); set(v) { field = v; invalidate() }
    var progress: Float = 0f; set(v) { field = v; invalidate() }
    var active: Int = 0
    var inactive: Int = 0
    var onSeek: ((Float) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (levels.isEmpty()) return
        val bar = 3f.dp
        val space = 2f.dp
        val count = ((width + space) / (bar + space)).toInt().coerceAtLeast(1)
        for (i in 0 until count) {
            val lv = levels[(i * levels.size / count).coerceIn(0, levels.lastIndex)].coerceIn(0.08f, 1f)
            val h = height * lv
            val x = i * (bar + space)
            rect.set(x, (height - h) / 2f, x + bar, (height + h) / 2f)
            paint.color = if (i.toFloat() / count < progress) active else inactive
            canvas.drawRoundRect(rect, bar / 2, bar / 2, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cb = onSeek ?: return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); progress = (e.x / width).coerceIn(0f, 1f) }
            MotionEvent.ACTION_MOVE -> progress = (e.x / width).coerceIn(0f, 1f)
            MotionEvent.ACTION_UP -> cb(progress)
            MotionEvent.ACTION_CANCEL -> {}
        }
        return true
    }
}

@SuppressLint("ViewConstructor")
class VoiceView(context: Context, private val env: BubbleEnv) : LinearLayout(context) {
    private val dot = View(context)
    private val button = FrameLayout(context)
    private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val spinner = ProgressBar(context).apply { isIndeterminate = true; visibility = View.GONE }
    private val wave = WaveformView(context)
    private val time: TextView = context.textView(null, Type.Time)
    private val speed: TextView = context.textView(null, Type.CaptionBold)
    /** #371: «→A» — расшифровать; текст расшифровки под волной. */
    private val transcribe: TextView = context.textView("→A", Type.CaptionBold).apply { setPadding(8.dp, 2.dp, 8.dp, 2.dp) }
    private val transcript: TextView = context.textView(null, Type.Preview).apply { visibility = View.GONE }
    private var pulse: android.animation.ObjectAnimator? = null
    private var att: AttachmentResponse? = null
    private var own = false
    private var unsubscribe: (() -> Unit)? = null

    init {
        // #402: сверху — кнопка и волна, под ними расшифровка на всю ширину (раньше — в колонке справа от кнопки)
        orientation = VERTICAL
        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        addView(top, LayoutParams(WRAP, WRAP))
        top.addView(button, LayoutParams(40.dp, 40.dp))
        button.addView(icon, FrameLayout.LayoutParams(MATCH, MATCH))
        button.addView(spinner, FrameLayout.LayoutParams(24.dp, 24.dp, Gravity.CENTER))
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        // #351: отступ от кнопки и между волной и временем.
        top.addView(col, LayoutParams(160.dp, WRAP).apply { marginStart = 12.dp })
        col.addView(wave, LayoutParams(MATCH, 26.dp))
        val row = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        col.addView(row, LayoutParams(MATCH, WRAP).apply { topMargin = 4.dp })
        row.addView(time)
        row.addView(dot, LayoutParams(7.dp, 7.dp).apply { marginStart = 6.dp })
        row.addView(View(context), LayoutParams(0, 0, 1f))
        row.addView(transcribe, LayoutParams(WRAP, WRAP).apply { marginEnd = 4.dp })
        row.addView(speed)
        addView(transcript, LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
        transcribe.contentDescription = context.getString(R.string.transcribe_action)
        transcribe.setOnClickListener { onTranscribe() }
        speed.setPadding(8.dp, 2.dp, 0, 2.dp)
        speed.setOnClickListener { VoicePlayer.cycleSpeed() }
        button.setOnClickListener { att?.let { VoicePlayer.toggle(context, env.vm, it, env.secretKey, meta?.invoke()); onUserPlay?.invoke(it.id) } }
        button.contentDescription = context.getString(R.string.chat_preview_voice_plain)
        wave.onSeek = { f -> if (VoicePlayer.currentId == att?.id) VoicePlayer.seekTo((f * VoicePlayer.durationMs).toInt()) }
    }

    var onUserPlay: ((String) -> Unit)? = null

    /** #371: тап по «→A»: готово — показать/скрыть текст; иначе — запросить (повтор после сбоя). */
    private fun onTranscribe() {
        val a = att ?: return
        val t = a.transcription
        if (t?.status == "DONE") { TranscriptState.toggle(a.id); render(); return }
        if (t?.status == "PENDING" || TranscriptState.isRequested(a.id)) return
        TranscriptState.request(a.id)
        render()
        env.scope.launch {
            runCatching { env.vm.api.requestTranscription(a.id) }
                .onFailure { TranscriptState.failed(a.id); render(); android.widget.Toast.makeText(context, ru.spiritus.android.ui.apiErrorText(context, it), android.widget.Toast.LENGTH_SHORT).show() }
        }
    }
    /** #330: что показать в мини-плеере (чат и имя отправителя). */
    var meta: (() -> VoicePlayer.Meta)? = null

    fun bind(a: AttachmentResponse, isOwn: Boolean) {
        att = a
        own = isOwn
        wave.levels = WaveformCodec.decode(a.waveform) ?: WaveformCodec.placeholder(a.id)
        render()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        unsubscribe = VoicePlayer.observe { render() }
        render()
    }

    override fun onDetachedFromWindow() {
        unsubscribe?.invoke(); unsubscribe = null
        super.onDetachedFromWindow()
    }

    private fun render() {
        val a = att ?: return
        val p = Theme.palette
        val fg = if (own) p.onBubbleOut else p.onBubbleIn
        val accent = if (own) p.onBubbleOut else p.accent
        val current = VoicePlayer.currentId == a.id
        val playing = current && VoicePlayer.playing
        button.background = oval(accent)
        icon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(if (own) p.bubbleOut else p.onAccent)
        spinner.visibility = if (current && VoicePlayer.loading) View.VISIBLE else View.GONE
        spinner.indeterminateTintList = android.content.res.ColorStateList.valueOf(if (own) p.bubbleOut else p.onAccent)
        icon.visibility = if (current && VoicePlayer.loading) View.INVISIBLE else View.VISIBLE
        wave.active = accent
        wave.inactive = withAlpha(fg, 0.35f)
        val dur = if (current && VoicePlayer.durationMs > 0) VoicePlayer.durationMs else (a.durationSec ?: 0) * 1000
        wave.progress = if (current && dur > 0) VoicePlayer.positionMs.toFloat() / dur else 0f
        time.text = formatDuration(((if (current && VoicePlayer.positionMs > 0) VoicePlayer.positionMs else dur) / 1000).takeIf { it > 0 })
        time.setTextColor(withAlpha(fg, 0.75f))
        // #351: точка видна и отправителю — пока голосовое не прослушали (синхронно с сервером).
        dot.visibility = if (VoicePlayedStore.unplayedDot(context, a, own)) View.VISIBLE else View.GONE
        dot.background = oval(accent)
        speed.visibility = if (current) View.VISIBLE else View.GONE
        // #371: расшифровка — если сервер умеет, не в секретном чате, только голосовые
        val canTranscribe = a.kind == "VOICE" && env.secretKey == null && env.vmOrNull?.transcriptionEnabled?.value == true
        val tr = a.transcription
        val pending = tr?.status == "PENDING" || (TranscriptState.isRequested(a.id) && tr?.status != "DONE" && tr?.status != "FAILED")
        transcribe.visibility = if (canTranscribe || tr != null) View.VISIBLE else View.GONE
        transcribe.setTextColor(accent)
        transcribe.background = roundRect(withAlpha(accent, 0.14f), 8f.dp)
        if (pending) {
            if (pulse == null) pulse = android.animation.ObjectAnimator.ofFloat(transcribe, View.ALPHA, 1f, 0.35f).apply {
                duration = 600; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE; start()
            }
        } else { pulse?.cancel(); pulse = null; transcribe.alpha = 1f }
        val showText = tr?.status == "DONE" && TranscriptState.isOpen(a.id)
        transcript.visibility = if (showText || tr?.status == "FAILED" && TranscriptState.isRequested(a.id)) View.VISIBLE else View.GONE
        transcript.text = when {
            tr?.status == "FAILED" -> context.getString(R.string.transcribe_failed)
            tr?.text.isNullOrBlank() -> context.getString(R.string.transcribe_empty)
            else -> tr?.text
        }
        transcript.setTextColor(if (tr?.status == "FAILED") withAlpha(fg, 0.6f) else fg)
        val sp = VoicePlayer.speed
        speed.text = "×" + if (sp == 1f) "1" else if (sp == 1.5f) "1.5" else "2"
        speed.setTextColor(accent)
    }
}

// ---------- Файл ----------

/** Файл/документ: значок, имя, размер; скачивание с прогрессом, паузой и отменой прямо на сообщении. */
@SuppressLint("ViewConstructor")
class FileView(context: Context, private val env: BubbleEnv) : LinearLayout(context) {
    private val iconBox = FrameLayout(context)
    private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER }
    private val name: TextView = context.textView(null, Type.Tab).apply { singleLine() }
    private val meta: TextView = context.textView(null, Type.Subtitle)
    private val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; visibility = View.GONE }
    private val pause = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; visibility = View.GONE }
    private val cancel = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; setImageResource(R.drawable.ic_close); visibility = View.GONE }
    private var att: AttachmentResponse? = null
    private var own = false
    private var job: Job? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 4.dp, 0, 4.dp)
        addView(iconBox, LayoutParams(44.dp, 44.dp))
        iconBox.addView(icon, FrameLayout.LayoutParams(MATCH, MATCH))
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        addView(col, LayoutParams(0, WRAP, 1f).apply { marginStart = 12.dp })
        col.addView(name)
        col.addView(bar, LayoutParams(MATCH, 4.dp).apply { topMargin = 6.dp })
        col.addView(meta, LayoutParams(WRAP, WRAP).apply { topMargin = 2.dp })
        addView(pause, LayoutParams(36.dp, 36.dp))
        addView(cancel, LayoutParams(36.dp, 36.dp))
        setOnClickListener { onTap() }
        setOnLongClickListener { env.onLongClick(it); true }
        pause.setOnClickListener { val a = att ?: return@setOnClickListener; val d = FileDownloads.state.value[a.id]; if (d?.paused == true) FileDownloads.resume(a.id) else FileDownloads.pause(a.id) }
        cancel.setOnClickListener { att?.let { FileDownloads.cancel(it.id) } }
    }

    fun bind(a: AttachmentResponse, isOwn: Boolean) {
        att = a
        own = isOwn
        name.text = a.fileName.ifBlank { context.getString(R.string.chat_attachment) }
        render(FileDownloads.state.value[a.id])
        // #24: автозагрузка файлов по настройкам сети и лимиту размера.
        if (env.autoDownload.allows(MediaKind.FILE, a.sizeBytes, NetworkInfo.isWifi(context)) && FileDownloads.state.value[a.id] == null) {
            env.scope.launch {
                if (!withContext(Dispatchers.IO) { isAttachmentCached(context, a.id) }) start(a, openWhenDone = false)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        job = env.scope.launch { FileDownloads.state.collect { m -> att?.let { render(m[it.id]) } } }
    }

    override fun onDetachedFromWindow() { job?.cancel(); super.onDetachedFromWindow() }

    private fun onTap() {
        val a = att ?: return
        val d = FileDownloads.state.value[a.id]
        when {
            d == null -> start(a, openWhenDone = true)
            d.paused -> FileDownloads.resume(a.id)
        }
    }

    private fun start(a: AttachmentResponse, openWhenDone: Boolean) {
        FileDownloads.start(
            key = a.id,
            block = { report -> downloadPossiblyDecrypted(context, env.vm, a.id, a.fileName, env.secretKey, report) },
            onDone = { file -> if (openWhenDone && file != null) openFile(context, file, a.contentType) },
            cleanup = { AttachmentCache.file(context, "att_${a.id}.enc.part").delete() },
        )
    }

    private fun render(d: FileDownloads.DownloadState?) {
        val a = att ?: return
        val p = Theme.palette
        val fg = if (own) p.onBubbleOut else p.onBubbleIn
        val accent = if (own) p.onBubbleOut else p.accent
        iconBox.background = oval(accent)
        icon.setImageResource(R.drawable.ic_file)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(if (own) p.bubbleOut else p.onAccent)
        name.setTextColor(fg)
        meta.setTextColor(withAlpha(fg, 0.7f))
        bar.visibility = if (d != null) View.VISIBLE else View.GONE
        pause.visibility = if (d != null) View.VISIBLE else View.GONE
        cancel.visibility = if (d != null) View.VISIBLE else View.GONE
        pause.setImageResource(if (d?.paused == true) R.drawable.ic_play else R.drawable.ic_pause)
        pause.imageTintList = android.content.res.ColorStateList.valueOf(fg)
        cancel.imageTintList = android.content.res.ColorStateList.valueOf(fg)
        bar.progressTintList = android.content.res.ColorStateList.valueOf(accent)
        if (d != null) {
            val f = d.fraction
            bar.isIndeterminate = f == null
            if (f != null) bar.progress = (f * 1000).toInt()
            meta.text = formatFileSize(d.read) + if (d.total > 0) " / ${formatFileSize(d.total)}" else ""
        } else {
            meta.text = formatFileSize(a.sizeBytes) + (a.durationSec?.let { " · ${formatDuration(it)}" } ?: "")
        }
    }
}

// ---------- Стикер ----------

/** Стикер 170 dp без пузыря: WebP/PNG, анимированный WebP/GIF, старый WebM (без звука, без аудиофокуса). */
@SuppressLint("ViewConstructor")
class StickerView(context: Context, private val env: BubbleEnv) : FrameLayout(context) {
    private val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private var texture: TextureView? = null
    private var player: MediaPlayer? = null
    private var att: AttachmentResponse? = null
    private var job: Job? = null
    private var path: String? = null
    private var failed = false

    init {
        addView(image, LayoutParams(MATCH, MATCH))
        roundClip(12f.dp)
        setOnClickListener { val a = att ?: return@setOnClickListener; if (failed) load(a) else a.stickerPackId?.let(env.onOpenStickerPack) }
        setOnLongClickListener { env.onLongClick(it); true }
        contentDescription = context.getString(R.string.chat_preview_sticker)
    }

    fun bind(a: AttachmentResponse?) {
        if (a?.id == att?.id && path != null) return
        att = a
        releaseVideo()
        image.setImageDrawable(null)
        background = roundRect(withAlpha(Theme.palette.muted, 0.12f), 12f.dp)
        if (a != null) load(a)
    }

    private fun load(a: AttachmentResponse) {
        failed = false
        job?.cancel()
        job = env.scope.launch {
            val file = runCatching {
                withContext(Dispatchers.IO) { AttachmentCache.obtain(context, stickerCacheKey(a)) { dest -> env.vm.api.downloadAttachmentTo(a.id, dest) } }
            }.getOrNull()
            if (att?.id != a.id) return@launch
            if (file == null || !file.exists() || file.length() == 0L) { failed = true; showError(); return@launch }
            path = file.absolutePath
            show(file)
        }
    }

    private suspend fun show(file: File) {
        val isImage = withContext(Dispatchers.IO) { stickerFileIsImage(file) }
        if (isImage) {
            val animated = withContext(Dispatchers.IO) { stickerFileIsAnimated(file) }
            val anim = if (animated) withContext(Dispatchers.IO) { decodeAnimatedSticker(file) } else null
            background = null
            if (anim != null) { image.setImageDrawable(anim); (anim as? Animatable)?.start(); return }
            val key = "sticker:${file.absolutePath}"
            val bmp = BitmapCache.get(key) ?: withContext(Dispatchers.IO) { decodeStickerBitmap(file) }?.also { BitmapCache.put(key, it) }
            if (bmp != null) image.setImageBitmap(bmp) else showError()
            return
        }
        playWebm(file.absolutePath)
    }

    private fun playWebm(p: String) {
        background = null
        val tv = TextureView(context).apply { isOpaque = false }
        texture = tv
        addView(tv, LayoutParams(MATCH, MATCH))
        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                val mp = MediaPlayer()
                player = mp
                runCatching { mp.setDataSource(p); mp.setSurface(Surface(st)); mp.prepareAsync() }.onFailure { failed = true }
                mp.setOnPreparedListener { it.setVolume(0f, 0f); it.isLooping = true; it.start() }
                mp.setOnErrorListener { _, _, _ -> failed = true; true }
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { runCatching { player?.release() }; player = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
    }

    private fun showError() {
        image.setImageResource(R.drawable.ic_retry)
        image.scaleType = ImageView.ScaleType.CENTER
        image.imageTintList = android.content.res.ColorStateList.valueOf(Theme.palette.muted)
    }

    private fun releaseVideo() {
        texture?.let { removeView(it) }
        texture = null
        runCatching { player?.release() }
        player = null
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        image.imageTintList = null
        path = null
    }

    override fun onDetachedFromWindow() {
        (image.drawable as? Animatable)?.stop()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        (image.drawable as? Animatable)?.start()
    }
}

// ---------- Видео и кружок ----------

/**
 * Видео (16:9 или по пропорциям) и кружок (190 dp, при воспроизведении раскрывается до 280 с перемоткой
 * по ободу, #14). Плеер создаётся, когда поверхность доступна, и освобождается при уходе строки с экрана.
 * Автозагрузка — по настройкам (#24); без неё — кнопка «Скачать» с прогрессом.
 */
@SuppressLint("ViewConstructor")
class VideoView(context: Context, private val env: BubbleEnv) : FrameLayout(context) {
    private val poster = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val texture = TextureView(context).apply { isOpaque = false }
    private val play = ImageView(context).apply {
        setImageResource(R.drawable.ic_play)
        scaleType = ImageView.ScaleType.CENTER
        background = oval(0x8C000000.toInt())
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
    }
    private val spinner = ProgressBar(context).apply { isIndeterminate = true; indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt()) }
    private val download: TextView = context.textView(null, Type.Strong).apply {
        setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(16.dp, 10.dp, 16.dp, 10.dp)
        background = roundRect(0x8C000000.toInt(), 20f.dp)
    }
    private val ring = RingView(context)
    private val duration: TextView = context.textView(null, Type.Time).apply {
        setTextColor(0xFFFFFFFF.toInt()); setPadding(6.dp, 2.dp, 6.dp, 2.dp); background = roundRect(0x73000000, 8f.dp)
    }

    private var att: AttachmentResponse? = null
    private var round = false
    private var filePath: String? = null
    private var player: MediaPlayer? = null
    private var playing = false
    private var expanded = false
    private var focus: MediaAudioFocus? = null
    private var loadJob: Job? = null
    private var autoLoading = false
    private var dlJob: Job? = null
    private var progressJob: Job? = null
    var maxWidth = 280.dp

    init {
        setBackgroundColor(0xFF000000.toInt())
        addView(poster, LayoutParams(MATCH, MATCH))
        addView(texture, LayoutParams(MATCH, MATCH))
        addView(ring, LayoutParams(MATCH, MATCH))
        addView(play, LayoutParams(52.dp, 52.dp, Gravity.CENTER))
        addView(spinner, LayoutParams(40.dp, 40.dp, Gravity.CENTER))
        addView(download, LayoutParams(WRAP, WRAP, Gravity.CENTER))
        addView(duration, LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(8.dp, 8.dp, 8.dp, 8.dp) })
        setOnClickListener { togglePlay() }
        setOnLongClickListener { env.onLongClick(it); true }
        download.setOnClickListener { manualDownload() }
        ring.onSeek = { f -> player?.let { p -> runCatching { p.seekTo((f * p.duration).toInt()) } } }
    }

    fun bind(a: AttachmentResponse) {
        if (texture.surfaceTextureListener == null) texture.surfaceTextureListener = surfaceListener
        if (a.id == att?.id) return
        release()
        att = a
        round = a.kind == "VIDEO_MESSAGE"
        expanded = false
        filePath = null
        roundClip(if (round) -1f else 12f.dp)
        poster.setImageDrawable(null)
        ring.visibility = View.GONE
        autoLoading = true
        updateUi()
        requestLayout()
        // #24: автозагрузка по настройкам; уже скачанное показываем всегда.
        loadJob?.cancel()
        loadJob = env.scope.launch {
            // Страховка от вечного спиннера: при сбое/отмене корутины флаг сбрасывается.
            try { loadAuto(a) } finally { if (att?.id == a.id && autoLoading) { autoLoading = false; updateUi() } }
        }
    }

    private suspend fun loadAuto(a: AttachmentResponse) {
        val cached = withContext(Dispatchers.IO) { isAttachmentCached(context, a.id) }
        val allowed = env.autoDownload.allows(MediaKind.VIDEO, a.sizeBytes, NetworkInfo.isWifi(context))
        // #453: автозагрузка запрещена — крутилку убираем (в finally), показываем кнопку «Скачать».
        if (!cached && !allowed) return
        val f = runCatching { withContext(Dispatchers.IO) { downloadPossiblyDecrypted(context, env.vm, a.id, "att_${a.id}.mp4", env.secretKey) } }.getOrNull()
        if (att?.id != a.id) return
        autoLoading = false
        if (f != null && f.exists() && f.length() > 0) onFileReady(f.absolutePath) else updateUi()
    }

    private fun manualDownload() {
        val a = att ?: return
        FileDownloads.start(
            key = a.id,
            block = { report -> downloadPossiblyDecrypted(context, env.vm, a.id, "att_${a.id}.mp4", env.secretKey, report) },
            onDone = { f -> if (att?.id == a.id && f != null && f.exists() && f.length() > 0) onFileReady(f.absolutePath) },
            cleanup = { AttachmentCache.file(context, "att_${a.id}.enc.part").delete() },
        )
        dlJob?.cancel()
        dlJob = env.scope.launch { FileDownloads.state.collect { m -> m[a.id]?.let { d -> download.text = d.fraction?.let { "${(it * 100).toInt()}%" } ?: "…" } } }
    }

    private suspend fun onFileReady(path: String) {
        filePath = path
        dlJob?.cancel()
        val a = att ?: return
        val frame = withContext(Dispatchers.IO) { posterFor(a.id, path) }
        if (att?.id == a.id) poster.setImageBitmap(frame)
        updateUi()
        // #284: MediaPlayer готовим только по тапу — до него виден постер. Раньше плеер (и аппаратный
        // декодер) создавался для каждого видимого видео: на Samsung декодеров не хватало, плеер падал с ошибкой.
        if (playing && texture.isAvailable) preparePlayer(texture.surfaceTexture!!, texture.width, texture.height)
    }

    private fun posterFor(id: String, path: String): Bitmap? = runCatching {
        val frameFile = AttachmentCache.file(context, "videoframe_$id.jpg")
        if (frameFile.exists() && frameFile.length() > 0) BitmapFactory.decodeFile(frameFile.absolutePath)
        else {
            val r = MediaMetadataRetriever()
            r.setDataSource(path)
            val f = r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            r.release()
            f?.also { runCatching { frameFile.outputStream().use { out -> it.compress(Bitmap.CompressFormat.JPEG, 85, out) } } }
        }
    }.getOrNull()

    private val surfaceListener: TextureView.SurfaceTextureListener by lazy { object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) { if (filePath != null && playing) preparePlayer(st, w, h) }
        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
            player?.let { if (it.videoWidth > 0) applyVideoTransform(texture, it.videoWidth, it.videoHeight, w, h, round) }
        }
        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { releasePlayer(); return true }
        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
    } }

    /** Плеер, который ещё готовится (prepareAsync) — второй не создаём. */
    private var preparing: MediaPlayer? = null

    private fun preparePlayer(st: SurfaceTexture, w: Int, h: Int) {
        if (player != null || preparing != null) return
        val path = filePath ?: return
        val f = focus ?: MediaAudioFocus(context.applicationContext, AudioAttributes.CONTENT_TYPE_MOVIE) { pausePlayer() }.also { focus = it }
        val mp = MediaPlayer()
        mp.setAudioAttributes(f.audioAttributes())
        preparing = mp
        runCatching { mp.setDataSource(path); mp.setSurface(Surface(st)); mp.prepareAsync() }.onFailure { onPlayerError(mp, -1, -1, it); return }
        mp.setOnPreparedListener { media ->
            val a = att ?: return@setOnPreparedListener
            if (media.videoWidth > 0 && media.videoHeight > 0) {
                AttachmentAspectStore.put(context, a.id, media.videoWidth, media.videoHeight)
                applyVideoTransform(texture, media.videoWidth, media.videoHeight, texture.width, texture.height, round)
                if (!round) requestLayout()
            }
            preparing = null
            player = media
            if (playing) startPlayer()
        }
        mp.setOnCompletionListener {
            focus?.abandon()
            playing = false
            runCatching { it.seekTo(0) }
            if (round) setExpanded(false)
            updateUi()
        }
        mp.setOnErrorListener { m, what, extra -> onPlayerError(m, what, extra, null); true }
    }

    /** #284: ошибка плеера — в журнал и тост, плеер освобождаем (следующий тап создаст новый). Внешнее приложение не открываем. */
    private fun onPlayerError(mp: MediaPlayer, what: Int, extra: Int, t: Throwable?) {
        ru.spiritus.android.core.AppLog.w("video", "MediaPlayer error what=$what extra=$extra kind=${att?.kind}", t)
        if (preparing === mp) preparing = null
        if (player === mp) player = null
        runCatching { mp.release() }
        progressJob?.cancel()
        focus?.abandon()
        playing = false
        if (round && expanded) setExpanded(false)
        updateUi()
        android.widget.Toast.makeText(context, context.getString(R.string.video_play_error), android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun togglePlay() {
        if (filePath == null) { if (att != null && download.visibility == View.VISIBLE) manualDownload(); return }
        // #265: обычное видео — на весь экран, кружок играет прямо в ленте.
        val open = env.onOpenVideo
        if (!round && open != null) { pausePlayer(); open(filePath!!); return }
        if (playing) pausePlayer()
        else {
            playing = true
            // #284: плеер создаётся по первому тапу и стартует, когда подготовится.
            if (player == null) { if (texture.isAvailable) preparePlayer(texture.surfaceTexture!!, texture.width, texture.height) }
            else startPlayer()
        }
        updateUi()
    }

    private fun startPlayer() {
        val mp = player ?: return
        if (focus?.request() == false) { playing = false; updateUi(); return }
        VoicePlayer.stop()
        mp.setVolume(1f, 1f)
        mp.start()
        // #351: кружок прослушан — синхронно и видно отправителю.
        att?.takeIf { round }?.let { VoicePlayedStore.markListened(context, env.vm, it.id, it.listenedByMe == true) }
        if (round) setExpanded(true)
        progressJob?.cancel()
        progressJob = env.scope.launch {
            while (playing) {
                runCatching { if (mp.duration > 0) ring.progress = mp.currentPosition.toFloat() / mp.duration }
                duration.text = "${formatDuration(mp.currentPosition / 1000)} / ${formatDuration(mp.duration / 1000)}"
                kotlinx.coroutines.delay(100)
            }
        }
    }

    private fun pausePlayer() {
        runCatching { player?.pause() }
        focus?.abandon()
        playing = false
        ring.paused = true
        updateUi()
    }

    private fun setExpanded(e: Boolean) {
        expanded = e
        ring.visibility = if (e) View.VISIBLE else View.GONE
        requestLayout()
    }

    private fun updateUi() {
        val a = att ?: return
        val hasFile = filePath != null
        val dl = FileDownloads.state.value[a.id]
        play.visibility = if (hasFile && !playing) View.VISIBLE else View.GONE
        spinner.visibility = if (!hasFile && autoLoading && dl == null) View.VISIBLE else View.GONE
        download.visibility = if (!hasFile && spinner.visibility != View.VISIBLE) View.VISIBLE else View.GONE
        if (download.visibility == View.VISIBLE && dl == null) download.text = context.getString(R.string.redesign_download_size, formatFileSize(a.sizeBytes))
        ring.paused = !playing
        if (!playing) duration.text = a.durationSec?.let { formatDuration(it) } ?: ""
        duration.visibility = if (duration.text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val avail = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: maxWidth
        val (w, h) = if (round) {
            val s = if (expanded) minOf(280.dp, (resources.displayMetrics.widthPixels * 0.78f).toInt()) else 190.dp
            s to s
        } else {
            val w = minOf(avail, maxWidth)
            val aspect = att?.let { AttachmentAspectStore.get(context, it.id) } ?: (16f / 9f)
            w to (w / aspect).toInt().coerceIn(120.dp, 420.dp)
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    private fun releasePlayer() {
        progressJob?.cancel()
        focus?.abandon()
        runCatching { player?.release() }
        runCatching { preparing?.release() }
        player = null
        preparing = null
        if (playing) { playing = false; post { updateUi() } }
    }

    private fun release() {
        loadJob?.cancel(); dlJob?.cancel()
        releasePlayer()
        if (expanded) setExpanded(false)
    }

    override fun onDetachedFromWindow() {
        releasePlayer()
        if (expanded) setExpanded(false)
        super.onDetachedFromWindow()
    }
}

/** Обод перемотки раскрытого кружка: тап/протяжка у края — перемотка по часовой от верха. */
class RingView(context: Context) : View(context) {
    var progress = 0f; set(v) { field = v; invalidate() }
    var paused = false; set(v) { field = v; invalidate() }
    var onSeek: ((Float) -> Unit)? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val arc = RectF()

    override fun onDraw(canvas: Canvas) {
        val sw = if (paused) 6f.dp else 4f.dp
        paint.strokeWidth = sw
        val r = minOf(width, height) / 2f - sw / 2 - 2f.dp
        val cx = width / 2f; val cy = height / 2f
        arc.set(cx - r, cy - r, cx + r, cy + r)
        paint.color = 0x47FFFFFF
        canvas.drawArc(arc, -90f, 360f, false, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawArc(arc, -90f, 360f * progress, false, paint)
        val a = Math.toRadians((-90f + 360f * progress).toDouble())
        canvas.drawCircle(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat(), if (paused) 7f.dp else 5f.dp, dot)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val cx = width / 2f; val cy = height / 2f
        val dx = e.x - cx; val dy = e.y - cy
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            val dist = sqrt(dx * dx + dy * dy)
            val outer = minOf(width, height) / 2f
            if (dist < outer - 28.dp || dist > outer) return false
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        val angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val f = ((angle + 90f + 360f) % 360f) / 360f
        progress = f
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_MOVE) onSeek?.invoke(f)
        return true
    }
}

/**
 * #371: какие расшифровки я запросил (готовая — раскрывается сама) и какие раскрыты. На время работы приложения.
 */
object TranscriptState {
    private val requested = HashSet<String>()
    private val open = HashSet<String>()
    fun request(id: String) { requested += id; open += id }
    fun failed(id: String) { requested -= id }
    fun isRequested(id: String) = id in requested
    fun isOpen(id: String) = id in open
    fun toggle(id: String) { if (!open.remove(id)) open += id }
}

