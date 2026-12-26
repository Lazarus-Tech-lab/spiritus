package ru.spiritus.android.ui.stickers

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.isAnimatedWebp
import ru.spiritus.android.ui.replaceFirstEmoji
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.EMOJI_EXPORT_SIZE
import ru.spiritus.android.ui.STICKER_EXPORT_SIZE
import ru.spiritus.android.ui.STICKER_TEXT_COLORS
import ru.spiritus.android.ui.StickerContent
import ru.spiritus.android.ui.StickerEditorTool
import ru.spiritus.android.ui.StickerStroke
import ru.spiritus.android.ui.StickerText
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.decodeStickerSource
import ru.spiritus.android.ui.drawStickerContent
import ru.spiritus.android.ui.encodeStickerWebp
import ru.spiritus.android.ui.exportSticker
import ru.spiritus.android.ui.exportStickerGif
import ru.spiritus.android.ui.kit.Dialog
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.iconButton
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.renderGifFrame
import ru.spiritus.android.ui.scanGifTimeline
import ru.spiritus.android.ui.stickerClampPan
import ru.spiritus.android.ui.stickerCoverSize
import ru.spiritus.android.ui.stickerHitText
import ru.spiritus.android.ui.stickerZoom
import ru.spiritus.android.ui.widgets.topBar

/**
 * Редактор стикера (#13, перенос на View #253): картинка → квадратный кадр (зум 0.2–6×, сдвиг),
 * ластик фона, кисть, подписи (цвет, размер, перетаскивание), эмодзи стикера (#169), экспорт
 * в WebP 512 px с альфой. GIF — только обрезка (анимированный GIF), WebM — загрузка как есть (#240).
 */
class StickerEditorScreen(private val packId: String, private val stickerId: String? = null) : AppScreen() {
    override val dest: Dest get() = Dest.StickerEditor(packId, stickerId)

    private var source: Bitmap? = null
    private var tool = StickerEditorTool.MOVE
    private var zoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var content = StickerContent()
    private var history: List<StickerContent> = emptyList()
    private var brush = 0.035f
    private var textColor = STICKER_TEXT_COLORS.first()
    private var textSize = 0.12f
    private var selectedText: Int? = null
    private var decoding = false
    private var busy = false
    private var liveStroke: StickerStroke? = null
    private var gifBytes: ByteArray? = null
    private var gifTimes: List<Int> = emptyList()
    private var webmBytes: ByteArray? = null
    /** #603: режим правки готового стикера; [loadedRev] — rev на момент открытия. */
    private var editing: StickerResponse? = null
    private var pickedNew = false
    /** Серверный анимированный WebP открыт статичным кадром — картинку из него сохранять нельзя. */
    private var animLocked = false
    private val locked get() = animLocked && !pickedNew
    private val isEdit get() = stickerId != null

    private lateinit var pick: TextView
    private lateinit var pickWebm: TextView
    private lateinit var webmHint: TextView
    private lateinit var canvasBox: FrameLayout
    private lateinit var canvas: EditorCanvas
    private lateinit var empty: TextView
    private lateinit var spinner: View
    private lateinit var error: TextView
    private lateinit var tools: LinearLayout
    private lateinit var options: LinearLayout
    private lateinit var hint: TextView
    private lateinit var undoBtn: View
    private lateinit var emoji: EditText
    private lateinit var save: TextView
    private lateinit var metaBox: LinearLayout
    private lateinit var bottomRow: LinearLayout
    /** #481: форма имени/эмодзи/слов — только для EMOJI-пака (kind приходит с сервера). */
    private var meta: EmojiMetaForm? = null
    private var kindLoaded = false
    private val emojiMode get() = meta != null
    private val outSize get() = if (emojiMode) EMOJI_EXPORT_SIZE else STICKER_EXPORT_SIZE

    override fun build(): View = context.vbox {
        bg { it.bg }
        topBar(string(R.string.sticker_editor_title), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val col = context.vbox { pad(16.dp, 8.dp, 16.dp, 16.dp); insetsPadding(bottom = true, ime = true) }
        scroll.addView(col)
        pick = col.button(string(R.string.sticker_editor_pick), filled = false) { pickImage() }
        // Видеостикер: WebM (например, из Telegram) — без редактирования, обрезку делает сервер.
        pickWebm = col.button(string(R.string.sticker_editor_pick_webm), filled = false) { pickWebm() }.also { it.margins(top = 8.dp) }
        webmHint = col.text(string(R.string.sticker_editor_webm_hint), Type.Caption, MATCH) { color { it.muted }; margins(top = 6.dp); visibility = View.GONE }

        canvasBox = SquareFrame(context).apply { clipToOutline = true }
        col.addView(canvasBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp })
        canvas = EditorCanvas(context)
        canvasBox.addView(canvas, FrameLayout.LayoutParams(MATCH, MATCH))
        empty = context.textView(string(R.string.sticker_editor_empty), Type.Preview).apply { gravity = Gravity.CENTER; setPadding(24.dp, 24.dp, 24.dp, 24.dp) }
        canvasBox.addView(empty, FrameLayout.LayoutParams(MATCH, MATCH))
        spinner = context.progress()
        canvasBox.addView(spinner, FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))

        error = col.text(null, Type.Preview, MATCH) { color { it.danger }; margins(top = 8.dp); visibility = View.GONE }
        val toolsScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        tools = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        toolsScroll.addView(tools)
        col.addView(toolsScroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp })
        options = context.vbox { }
        col.addView(options, LinearLayout.LayoutParams(MATCH, WRAP))
        hint = col.text(null, Type.Caption, MATCH) { color { it.muted }; margins(top = 8.dp) }
        metaBox = context.vbox { }
        col.addView(metaBox, LinearLayout.LayoutParams(MATCH, WRAP))

        val bottom = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        col.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 16.dp })
        bottomRow = bottom
        undoBtn = bottom.iconButton(R.drawable.ic_undo, string(R.string.sticker_editor_undo), { it.text }) { undo() }
        // #169: эмодзи стикера — по нему в чате появляются подсказки стикеров.
        emoji = textField(context, "😀").apply { filters = arrayOf(android.text.InputFilter.LengthFilter(8)); gravity = Gravity.CENTER }
        bottom.addView(emoji, LinearLayout.LayoutParams(88.dp, 48.dp).apply { marginStart = 8.dp; marginEnd = 8.dp })
        save = bottom.button(string(R.string.sticker_editor_save)) { save() }
        save.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f)
        render()
    }

    override fun onShown() {
        if (kindLoaded) return
        launch {
            val kind = runCatching { vm.api.stickerPackDetail(packId).pack.kind }.getOrNull()
            if (kind == null) {
                // повторим при следующем показе экрана
                app.toast(context.getString(R.string.common_server_error))
                return@launch
            }
            kindLoaded = true
            val cur = if (stickerId != null) runCatching { vm.api.stickerPackDetail(packId).stickers.firstOrNull { it.id == stickerId } }.getOrNull() else null
            editing = cur
            if (kind == "EMOJI" && meta == null) {
                meta = (if (cur != null) EmojiMetaForm(context, app.overlays, cur.name.orEmpty(), cur.emojis.ifEmpty { listOfNotNull(cur.emoji) }, cur.keywords) else EmojiMetaForm(context, app.overlays))
                    .also { metaBox.addView(it.view) }
                emoji.visibility = View.GONE
                Theme.apply(metaBox)
            } else if (cur != null) {
                emoji.setText((cur.emojis.firstOrNull() ?: cur.emoji).orEmpty())
            }
            if (cur != null) loadCurrent(cur)
            render()
        }
    }

    private fun render() {
        val p = Theme.palette
        val src = source
        pick.text = string(if (src == null) R.string.sticker_editor_pick else R.string.sticker_editor_change)
        pick.isEnabled = !busy && !decoding; pickWebm.isEnabled = !busy && !decoding
        webmHint.visibility = if (webmBytes != null) View.VISIBLE else View.GONE
        canvasBox.background = roundRect(p.surf, 16f.dp)
        empty.visibility = if (src == null && !decoding) View.VISIBLE else View.GONE
        empty.setTextColor(p.muted)
        spinner.visibility = if (decoding) View.VISIBLE else View.GONE
        canvas.invalidate()

        tools.removeAllViews()
        // Анимация (GIF) — только обрезка: инструменты рисования скрыты.
        val list = if (locked) emptyList() else if (gifBytes != null || webmBytes != null) listOf(StickerEditorTool.MOVE) else StickerEditorTool.entries
        for (t in list) tools.addView(chip(string(toolLabel(t)), t == tool) { tool = t; selectedText = null; render() },
            LinearLayout.LayoutParams(WRAP, 36.dp).apply { marginEnd = 8.dp })

        options.removeAllViews()
        when (tool) {
            StickerEditorTool.ERASE, StickerEditorTool.DRAW -> {
                options.text(string(R.string.sticker_editor_brush_size), Type.CaptionBold, MATCH) { margins(top = 8.dp) }
                options.addView(slider(0.01f, 0.12f, brush, { brush = it }, null))
                if (tool == StickerEditorTool.DRAW) options.addView(colorRow { c -> textColor = c; render() })
            }
            StickerEditorTool.TEXT -> {
                // Создание подписи (#13-фикс): кнопка «Добавить подпись».
                options.button(string(R.string.sticker_editor_text_add), filled = false) { textDialog(null) }.also { it.margins(top = 8.dp) }
                options.addView(colorRow { c ->
                    textColor = c
                    // выбранную подпись перекрашиваем сразу, с откатом по «Отменить»
                    val idx = selectedText
                    if (idx != null && idx in content.texts.indices) commit(content.copy(texts = content.texts.toMutableList().also { it[idx] = it[idx].copy(color = c) }))
                    render()
                })
                options.text(string(R.string.sticker_editor_text_size), Type.CaptionBold, MATCH) { margins(top = 8.dp) }
                options.addView(slider(0.04f, 0.35f, textSize, { textSize = it }) {
                    // Размер применяется к выбранной подписи — с откатом по «Отменить».
                    val idx = selectedText
                    if (idx != null && idx in content.texts.indices && content.texts[idx].size != textSize) {
                        commit(content.copy(texts = content.texts.toMutableList().also { it[idx] = it[idx].copy(size = textSize) }))
                        canvas.invalidate()
                    }
                })
                if (selectedText?.let { content.texts.getOrNull(it) } != null) {
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    row.button(string(R.string.sticker_editor_text_edit), filled = false) { textDialog(selectedText) }
                        .also { it.layoutParams = LinearLayout.LayoutParams(0, 44.dp, 1f).apply { marginEnd = 8.dp } }
                    row.button(string(R.string.sticker_editor_text_delete), filled = false) {
                        val i = selectedText ?: return@button
                        commit(content.copy(texts = content.texts.filterIndexed { j, _ -> j != i })); selectedText = null; render()
                    }.also { it.layoutParams = LinearLayout.LayoutParams(0, 44.dp, 1f) }
                    options.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 4.dp })
                }
            }
            StickerEditorTool.MOVE -> {}
        }
        hint.text = if (locked) string(R.string.sticker_editor_animated_locked) else string(when (tool) {
            StickerEditorTool.MOVE -> R.string.sticker_editor_hint_move
            StickerEditorTool.ERASE -> R.string.sticker_editor_hint_erase
            StickerEditorTool.DRAW -> R.string.sticker_editor_hint_draw
            StickerEditorTool.TEXT -> R.string.sticker_editor_hint_text
        })
        undoBtn.isEnabled = history.isNotEmpty() && !busy
        undoBtn.alpha = if (undoBtn.isEnabled) 1f else 0.4f
        save.isEnabled = src != null && !busy && !decoding && kindLoaded
        save.alpha = if (save.isEnabled) 1f else 0.5f
        save.text = string(if (busy) R.string.sticker_editor_saving else R.string.sticker_editor_save)
        Theme.apply(options); Theme.apply(tools)
    }

    private fun toolLabel(t: StickerEditorTool) = when (t) {
        StickerEditorTool.MOVE -> R.string.sticker_editor_tool_move
        StickerEditorTool.ERASE -> R.string.sticker_editor_tool_erase
        StickerEditorTool.DRAW -> R.string.sticker_editor_tool_draw
        StickerEditorTool.TEXT -> R.string.sticker_editor_tool_text
    }

    private fun chip(label: String, on: Boolean, onClick: () -> Unit) = context.textView(label, Type.Tab).apply {
        val p = Theme.palette
        gravity = Gravity.CENTER; setPadding(16.dp, 0, 16.dp, 0)
        setTextColor(if (on) p.onAccent else p.text)
        background = rippleBg(roundRect(if (on) p.accent else p.soft, 18f.dp), 18f.dp)
        setOnClickListener { onClick() }
    }

    private fun colorRow(onPick: (Int) -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL; setPadding(0, 8.dp, 0, 0)
        for (c in STICKER_TEXT_COLORS) addView(View(context).apply {
            background = oval(c).apply { if (c == textColor) setStroke(3.dp, Theme.palette.accent) else setStroke(1.dp, Theme.palette.line) }
            setOnClickListener { onPick(c) }
        }, LinearLayout.LayoutParams(28.dp, 28.dp).apply { marginEnd = 8.dp })
    }

    private fun slider(min: Float, max: Float, value: Float, onChange: (Float) -> Unit, onStop: (() -> Unit)?) = SeekBar(context).apply {
        this.max = 1000
        progress = ((value - min) / (max - min) * 1000).toInt()
        val a = ColorStateList.valueOf(Theme.palette.accent)
        progressTintList = a; thumbTintList = a
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) onChange(min + (max - min) * p / 1000f) }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) { onStop?.invoke() }
        })
    }

    private fun commit(next: StickerContent) {
        history = (history + content).takeLast(40)
        content = next
    }

    private fun undo() {
        val last = history.lastOrNull() ?: return
        content = last; history = history.dropLast(1); selectedText = null
        render()
    }

    private fun showError(text: String?) {
        error.text = text; error.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun reset(bitmap: Bitmap) {
        source = bitmap
        content = StickerContent(); history = emptyList()
        zoom = 1f; panX = 0f; panY = 0f
        selectedText = null
        tool = StickerEditorTool.MOVE
        showError(null)
    }

    private fun readBytes(uri: Uri): ByteArray? = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()

    /** #603: скачиваем текущий файл стикера и открываем как выбранный (картинка, GIF или WebM). */
    private suspend fun loadCurrent(cur: StickerResponse) {
        decoding = true; render()
        val file = withContext(Dispatchers.IO) {
            runCatching {
                java.io.File(context.cacheDir, "sticker_edit_${cur.id}_${cur.rev}").also { vm.api.downloadStickerTo(packId, cur.id, it, cur.rev) }
            }.getOrNull()
        }
        if (file == null) { decoding = false; showError(string(R.string.sticker_editor_pick_error)); render(); return }
        val head = withContext(Dispatchers.IO) { runCatching { file.inputStream().use { ins -> ByteArray(32).also { ins.read(it) } } }.getOrNull() }
        val isWebm = head != null && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
        animLocked = head != null && isAnimatedWebp(head)
        if (isWebm) loadWebm(Uri.fromFile(file)) else loadImage(Uri.fromFile(file))
    }

    private fun pickImage() = app.launch(ActivityResultContracts.GetContent(), "image/*") { uri ->
        uri ?: return@launch
        decoding = true; pickedNew = true; render()
        launch { loadImage(uri) }
    }

    private suspend fun loadImage(uri: Uri) {
        run {
            // Сначала пробуем анимацию: GIF читаем целиком — байты нужны и для превью, и для экспорта.
            val bytes = withContext(Dispatchers.IO) { readBytes(uri) }
            val timeline = bytes?.let { withContext(Dispatchers.Default) { scanGifTimeline(it) } }
            val bitmap = withContext(Dispatchers.IO) { if (timeline != null && bytes != null) renderGifFrame(bytes, timeline.timesMs.first()) else decodeStickerSource(context, uri) }
            decoding = false
            if (bitmap == null) showError(string(R.string.sticker_editor_pick_error))
            else {
                gifBytes = if (timeline != null) bytes else null
                gifTimes = timeline?.timesMs ?: emptyList()
                webmBytes = null
                reset(bitmap)
            }
            render()
        }
    }

    private fun pickWebm() = app.launch(ActivityResultContracts.GetContent(), "video/webm") { uri ->
        uri ?: return@launch
        decoding = true; pickedNew = true; render()
        launch { loadWebm(uri) }
    }

    private suspend fun loadWebm(uri: Uri) {
        run {
            val bytes = withContext(Dispatchers.IO) { readBytes(uri) }
            val isWebm = bytes != null && bytes.size >= 4 && bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() && bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
            // Превью — первый кадр (альфу MediaMetadataRetriever не отдаёт — фон будет непрозрачным).
            val frame = if (isWebm) withContext(Dispatchers.IO) {
                val r = android.media.MediaMetadataRetriever()
                try { r.setDataSource(context, uri); r.getFrameAtTime(0) } catch (e: Exception) { null } finally { runCatching { r.release() } }
            } else null
            decoding = false
            if (!isWebm) showError(string(R.string.sticker_editor_pick_error))
            else {
                webmBytes = bytes; gifBytes = null; gifTimes = emptyList()
                reset(frame ?: Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888))
            }
            render()
        }
    }

    private fun save() {
        val bitmap = source ?: return
        if (busy) return
        val form = meta
        if (form != null && !form.validate()) return
        busy = true; showError(null); render()
        val emo = if (form != null) form.emojis.firstOrNull().orEmpty() else emoji.text.toString().trim()
        val nm = form?.name
        val emojis = form?.emojis
        val kws = form?.keywords
        val size = outSize
        val cur = editing
        val imageDirty = !locked && (pickedNew || history.isNotEmpty() || content != StickerContent() || zoom != 1f || panX != 0f || panY != 0f)
        launch {
            try {
                if (cur != null) {
                    // #603: правка готового стикера — замена картинки (PUT content) и/или эмодзи (PATCH).
                    if (imageDirty) {
                        val gif = gifBytes
                        val webm = webmBytes
                        when {
                            webm != null -> vm.api.replaceStickerBytes(packId, cur.id, webm, "sticker.webm", "video/webm")
                            gif != null -> {
                                val bytes = withContext(Dispatchers.Default) { exportStickerGif(gif, gifTimes, zoom, panX, panY, size) }
                                if (bytes == null) { showError(string(R.string.sticker_editor_pick_error)); return@launch }
                                vm.api.replaceStickerBytes(packId, cur.id, bytes, "sticker.gif", "image/gif")
                            }
                            else -> {
                                val bytes = withContext(Dispatchers.Default) {
                                    val exported = exportSticker(bitmap, zoom, panX, panY, content, size)
                                    encodeStickerWebp(exported).also { exported.recycle() }
                                }
                                vm.api.replaceStickerBytes(packId, cur.id, bytes, "sticker.webp", "image/webp")
                            }
                        }
                    }
                    val newEmojis = emojis ?: replaceFirstEmoji(cur.emojis.ifEmpty { listOfNotNull(cur.emoji) }, emo)
                    val oldEmojis = cur.emojis.ifEmpty { listOfNotNull(cur.emoji) }
                    if (form != null && (nm != cur.name.orEmpty() || newEmojis != oldEmojis || kws != cur.keywords) || form == null && newEmojis != oldEmojis) {
                        vm.api.updateSticker(packId, cur.id, if (form != null) nm else null, newEmojis, kws)
                    }
                    vm.notifyStickerPacksChanged()
                    close()
                    return@launch
                }
                val gif = gifBytes
                val webm = webmBytes
                when {
                    webm != null -> vm.api.addStickerBytes(packId, webm, "sticker.webm", "video/webm", emo, nm, emojis, kws)
                    gif != null -> {
                        val bytes = withContext(Dispatchers.Default) { exportStickerGif(gif, gifTimes, zoom, panX, panY, size) }
                        if (bytes == null) { showError(string(R.string.sticker_editor_pick_error)); return@launch }
                        vm.api.addStickerBytes(packId, bytes, "sticker.gif", "image/gif", emo, nm, emojis, kws)
                    }
                    else -> {
                        val bytes = withContext(Dispatchers.Default) {
                            val exported = exportSticker(bitmap, zoom, panX, panY, content, size)
                            encodeStickerWebp(exported).also { exported.recycle() }
                        }
                        vm.api.addStickerBytes(packId, bytes, "sticker.webp", "image/webp", emo, nm, emojis, kws)
                    }
                }
                vm.notifyStickerPacksChanged()
                close()
            } catch (e: Exception) {
                val msg = apiErrorText(context, e)
                // «name already used» — у поля имени, остальное — общей строкой
                if (form != null && (msg.startsWith("name") || msg.contains("sticker name"))) form.setNameError(msg) else showError(msg)
            } finally {
                busy = false
                if (!isDestroyed) render()
            }
        }
    }

    /** Подпись: новая (index == null, в центр кадра) или правка выбранной. */
    private fun textDialog(index: Int?) {
        val initial = index?.let { content.texts.getOrNull(it)?.text }.orEmpty()
        lateinit var field: EditText
        var pickedColor = index?.let { content.texts.getOrNull(it)?.color } ?: textColor
        lateinit var colors: LinearLayout
        fun paintColors() {
            for (i in 0 until colors.childCount) {
                val c = STICKER_TEXT_COLORS[i]
                colors.getChildAt(i).background = oval(c).apply { if (c == pickedColor) setStroke(3.dp, Theme.palette.accent) else setStroke(1.dp, Theme.palette.line) }
            }
        }
        app.overlays.show(Dialog(context, string(R.string.sticker_editor_add_text), body = {
            field = add(textField(context, string(R.string.sticker_editor_text_hint)), MATCH, WRAP) { setText(initial); maxLines = 3 }
            colors = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 12.dp, 0, 0) }
            STICKER_TEXT_COLORS.forEach { c -> colors.addView(View(context).apply { setOnClickListener { pickedColor = c; paintColors() } }, LinearLayout.LayoutParams(28.dp, 28.dp).apply { marginEnd = 8.dp }) }
            addView(colors)
            paintColors()
        }, buttons = listOf(
            string(R.string.common_cancel) to { true },
            string(R.string.common_done) to {
                val v = field.text.toString().trim()
                if (v.isNotEmpty()) {
                    textColor = pickedColor
                    if (index == null) {
                        commit(content.copy(texts = content.texts + StickerText(v, 0.5f, 0.5f, textSize, pickedColor)))
                        selectedText = content.texts.lastIndex
                    } else if (index in content.texts.indices) {
                        commit(content.copy(texts = content.texts.toMutableList().also { it[index] = it[index].copy(text = v, color = pickedColor) }))
                        selectedText = index
                    }
                    render()
                }
                v.isNotEmpty()
            },
        )))
    }

    /** Квадрат по ширине. */
    private class SquareFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, widthMeasureSpec)
    }

    /** Холст кадра: слой вне экрана, чтобы ластик (DST_OUT) вырезал только содержимое, не фон превью. */
    @SuppressLint("ViewConstructor")
    private inner class EditorCanvas(context: Context) : View(context) {
        init { setLayerType(LAYER_TYPE_HARDWARE, Paint()) }

        private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { applyTransform(d.scaleFactor, 0f, 0f); return true }
        })
        private var lastX = 0f; private var lastY = 0f
        private var points: MutableList<Float>? = null
        private var dragText = false
        private var moved = false
        private var downX = 0f; private var downY = 0f

        private fun applyTransform(zoomChange: Float, dx: Float, dy: Float) {
            val src = source ?: return
            val newZoom = stickerZoom(zoom * zoomChange)
            val (w, h) = stickerCoverSize(src.width.toFloat(), src.height.toFloat(), newZoom)
            zoom = newZoom
            val (nx, ny) = stickerClampPan(panX + dx / width, panY + dy / height, w, h)
            panX = nx; panY = ny
            invalidate()
        }

        override fun onDraw(c: Canvas) {
            val src = source ?: return
            // Штрих, который рисуется сейчас, поверх уже зафиксированных (#13-фикс).
            drawStickerContent(c, width.toFloat(), src, zoom, panX, panY, liveStroke?.let { content.copy(strokes = content.strokes + it) } ?: content)
        }

        private fun stroke(p: List<Float>) = StickerStroke(p.toList(), brush, tool == StickerEditorTool.ERASE, if (tool == StickerEditorTool.ERASE) 0xFFFFFFFF.toInt() else textColor)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (source == null || busy) return false
            parent?.requestDisallowInterceptTouchEvent(true)
            val nx = e.x / width; val ny = e.y / height
            when (tool) {
                StickerEditorTool.MOVE -> {
                    scaler.onTouchEvent(e)
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { lastX = e.x; lastY = e.y }
                        MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_POINTER_DOWN -> { lastX = e.getX(0); lastY = e.getY(0) }
                        MotionEvent.ACTION_MOVE -> if (!scaler.isInProgress && e.pointerCount == 1) { applyTransform(1f, e.x - lastX, e.y - lastY); lastX = e.x; lastY = e.y }
                    }
                }
                StickerEditorTool.ERASE, StickerEditorTool.DRAW -> when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { points = mutableListOf(nx, ny); liveStroke = stroke(points!!); invalidate() }
                    MotionEvent.ACTION_MOVE -> points?.let { p -> p += nx; p += ny; liveStroke = stroke(p); invalidate() }
                    MotionEvent.ACTION_UP -> {
                        val p = points; points = null; liveStroke = null
                        if (p != null && p.size >= 2) { commit(content.copy(strokes = content.strokes + stroke(p))); render() } else invalidate()
                    }
                    MotionEvent.ACTION_CANCEL -> { points = null; liveStroke = null; invalidate() }
                }
                StickerEditorTool.TEXT -> when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x; downY = e.y; moved = false
                        val hit = stickerHitText(content.texts, nx, ny)
                        dragText = hit != null
                        if (hit != null) { selectedText = hit; textSize = content.texts[hit].size; history = (history + content).takeLast(40) }
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (kotlin.math.hypot(e.x - downX, e.y - downY) > 8.dp) moved = true
                        val i = selectedText
                        if (dragText && i != null && i in content.texts.indices) {
                            content = content.copy(texts = content.texts.toMutableList().also { it[i] = it[i].copy(x = nx.coerceIn(0f, 1f), y = ny.coerceIn(0f, 1f)) })
                            invalidate()
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        // Тап мимо подписи снимает выделение; захват без сдвига не засоряет историю.
                        if (!moved) { if (dragText) history = history.dropLast(1) else selectedText = null }
                        render()
                    }
                }
            }
            return true
        }
    }
}
