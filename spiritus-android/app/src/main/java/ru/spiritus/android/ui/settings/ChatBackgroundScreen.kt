package ru.spiritus.android.ui.settings

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import ru.spiritus.android.ui.widgets.switchRow
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.core.ChatBackgroundSpec
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.BackgroundView
import ru.spiritus.android.ui.widgets.topBar
import java.io.ByteArrayOutputStream

/**
 * #318: «Фон чата» — общий ([chatId] null, из Настроек) или свой для чата (из меню чата). Превью с
 * пузырями поверх фона, тип (цвет / градиент / картинка), ползунки размытия и затемнения.
 * «Применить» — на сервер (синхронизация на все устройства), «Сбросить» — свой → общий, общий → тема.
 * «Поделиться» (для чата) — отправить фон собеседнику сообщением-карточкой.
 */
class ChatBackgroundScreen(private val chatId: String?, private val forAll: Boolean = false) : AppScreen() {
    override val dest: Dest get() = Dest.ChatBackground(chatId, forAll)

    private var spec = ChatBackgroundSpec()
    /** Своя картинка, выбранная в этой сессии экрана (до загрузки на сервер). */
    private var localImage: Bitmap? = null
    private var localImageBytes: ByteArray? = null
    private var busy = false

    private lateinit var preview: BackgroundView
    private lateinit var options: LinearLayout
    private lateinit var tabs: LinearLayout

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(when { forAll -> R.string.bg_title_for_all; chatId == null -> R.string.bg_title_all; else -> R.string.bg_title_chat }), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val col = context.vbox { pad(16.dp, 8.dp, 16.dp, 24.dp); insetsPadding(bottom = true) }
        scroll.addView(col)

        // Превью: фон + два пузыря, как в ленте.
        val box = FrameLayout(context).apply { background = roundRect(0, 18f.dp); clipToOutline = true }
        preview = BackgroundView(context).apply { fallbackColor = Theme.palette.chatBg }
        box.addView(preview, FrameLayout.LayoutParams(MATCH, MATCH))
        val bubbles = context.vbox { pad(14.dp, 14.dp, 14.dp, 14.dp); gravity = Gravity.BOTTOM }
        bubbles.addView(previewBubble(string(R.string.bg_preview_in), false), LinearLayout.LayoutParams(WRAP, WRAP))
        bubbles.addView(previewBubble(string(R.string.bg_preview_out), true), LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END; topMargin = 8.dp })
        box.addView(bubbles, FrameLayout.LayoutParams(MATCH, MATCH))
        col.addView(box, LinearLayout.LayoutParams(MATCH, 260.dp))

        tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        col.addView(tabs, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 14.dp })
        options = context.vbox { }
        col.addView(options, LinearLayout.LayoutParams(MATCH, WRAP))

        val actions = context.vbox { margins(top = 18.dp) }
        col.addView(actions)
        actions.button(string(R.string.bg_apply)) { apply() }
        actions.button(string(R.string.bg_reset), filled = false) { reset() }.also { it.margins(top = 8.dp) }
        if (chatId != null && !forAll) actions.button(string(R.string.bg_share), filled = false) { share() }.also { it.margins(top = 8.dp) }
        // #405: подсказка — фон увидят все участники, каждый может отключить у себя
        if (forAll) actions.text(string(R.string.bg_for_all_hint), Type.Caption, MATCH) { margins(top = 12.dp); color { it.muted } }

        // Текущий фон этого места (свой или общий; #405 — фон чата для всех) — стартовое значение.
        if (forAll && chatId != null) launch {
            runCatching { vm.api.chat(chatId) }.getOrNull()?.wallpaper?.let { ChatBackgroundSpec.fromJson(it) }?.let { spec = it; render() }
        } else (if (chatId != null) vm.backgrounds.value[chatId] ?: vm.backgrounds.value[null] else vm.backgrounds.value[null])?.let { spec = it }
        render()
    }

    private fun previewBubble(t: String, out: Boolean): TextView = context.textView(t, Type.Bubble).apply {
        val p = Theme.palette
        setTextColor(if (out) p.onBubbleOut else p.onBubbleIn)
        setPadding(12.dp, 8.dp, 12.dp, 8.dp)
        background = roundRect(if (out) p.bubbleOut else p.bubbleIn, 16f.dp)
    }

    private fun render() {
        if (spec.type == ChatBackgroundSpec.TYPE_IMAGE && localImage != null) preview.bindLocalImage(localImage, spec) else preview.bind(spec, scope)
        renderTabs()
        renderOptions()
    }

    private fun renderTabs() {
        tabs.removeAllViews()
        val p = Theme.palette
        for ((type, label) in listOf(ChatBackgroundSpec.TYPE_COLOR to R.string.bg_type_color, ChatBackgroundSpec.TYPE_GRADIENT to R.string.bg_type_gradient, ChatBackgroundSpec.TYPE_IMAGE to R.string.bg_type_image)) {
            val on = spec.type == type
            tabs.addView(context.textView(string(label), Type.Tab).apply {
                gravity = Gravity.CENTER; setPadding(14.dp, 0, 14.dp, 0)
                setTextColor(if (on) p.onAccent else p.text)
                background = rippleBg(roundRect(if (on) p.accent else p.soft, 18f.dp), 18f.dp)
                setOnClickListener { selectType(type) }
            }, LinearLayout.LayoutParams(WRAP, 36.dp).apply { marginEnd = 8.dp })
        }
    }

    private fun selectType(type: String) {
        spec = when (type) {
            ChatBackgroundSpec.TYPE_COLOR -> spec.copy(type = type, color = if (spec.type == ChatBackgroundSpec.TYPE_COLOR) spec.color else ChatBackgroundSpec.PRESET_COLORS.first(), color2 = null)
            ChatBackgroundSpec.TYPE_GRADIENT -> ChatBackgroundSpec.PRESET_GRADIENTS.first().let { (a, b) -> spec.copy(type = type, color = a, color2 = b) }
            else -> { if (spec.attachmentId == null && localImage == null) pickImage(); spec.copy(type = type) }
        }
        render()
    }

    private fun renderOptions() {
        options.removeAllViews()
        val swatches = FlowLayout(context, 10.dp)
        when (spec.type) {
            ChatBackgroundSpec.TYPE_COLOR -> for (c in ChatBackgroundSpec.PRESET_COLORS) swatches.addView(swatch(GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(ChatBackgroundSpec.parseColor(c))
            }, spec.color == c) { spec = spec.copy(color = c); render() }, LinearLayout.LayoutParams(40.dp, 40.dp))
            ChatBackgroundSpec.TYPE_GRADIENT -> for ((a, b) in ChatBackgroundSpec.PRESET_GRADIENTS) swatches.addView(swatch(GradientDrawable(
                GradientDrawable.Orientation.TL_BR, intArrayOf(ChatBackgroundSpec.parseColor(a), ChatBackgroundSpec.parseColor(b))).apply { shape = GradientDrawable.OVAL },
                spec.color == a && spec.color2 == b) { spec = spec.copy(color = a, color2 = b); render() }, LinearLayout.LayoutParams(40.dp, 40.dp))
            else -> options.button(string(R.string.bg_pick_image), filled = false) { pickImage() }.also { it.margins(top = 12.dp) }
        }
        if (swatches.childCount > 0) options.addView(swatches, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 12.dp })
        if (spec.type == ChatBackgroundSpec.TYPE_GRADIENT)
            slider(string(R.string.bg_angle), spec.angle / 360f) { spec = spec.copy(angle = (it * 360).toInt()); preview.bind(spec, scope) }
        if (spec.type == ChatBackgroundSpec.TYPE_IMAGE)
            slider(string(R.string.bg_blur), spec.blur) { spec = spec.copy(blur = it); refreshPreview() }
        slider(string(R.string.bg_dim), spec.dim) { spec = spec.copy(dim = it); refreshPreview() }
        // #401: не сжимать фон при открытой клавиатуре
        options.addView(View(context), LinearLayout.LayoutParams(MATCH, 8.dp))
        options.switchRow(string(R.string.bg_fixed), string(R.string.bg_fixed_hint), spec.fixed) { spec = spec.copy(fixed = it); refreshPreview() }
        Theme.apply(options)
    }

    private fun refreshPreview() {
        if (spec.type == ChatBackgroundSpec.TYPE_IMAGE && localImage != null) preview.bindLocalImage(localImage, spec) else preview.bind(spec, scope)
    }

    private fun swatch(d: android.graphics.drawable.Drawable, selected: Boolean, onClick: () -> Unit) = View(context).apply {
        val p = Theme.palette
        background = android.graphics.drawable.LayerDrawable(arrayOf(d, GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(0); setStroke(if (selected) 3.dp else 1.dp, if (selected) p.accent else p.line)
        }))
        setOnClickListener { onClick() }
    }

    private fun slider(label: String, value: Float, onChange: (Float) -> Unit) {
        options.text(label, Type.CaptionBold, MATCH) { margins(top = 14.dp); color { it.muted } }
        options.addView(SeekBar(context).apply {
            max = 1000; progress = (value.coerceIn(0f, 1f) * 1000).toInt()
            val a = ColorStateList.valueOf(Theme.palette.accent)
            progressTintList = a; thumbTintList = a
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) onChange(p / 1000f) }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun pickImage() = app.launch(ActivityResultContracts.GetContent(), "image/*") { uri: Uri? ->
        uri ?: return@launch
        launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ru.spiritus.android.ui.decodeSampled({ context.contentResolver.openInputStream(uri) }, 2048) ?: return@runCatching null
                    ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() to bmp
                }.getOrNull()
            }
            if (bytes == null) { app.toast(string(R.string.common_error_generic)); return@launch }
            localImageBytes = bytes.first
            localImage = bytes.second
            spec = spec.copy(type = ChatBackgroundSpec.TYPE_IMAGE, attachmentId = null)
            render()
        }
    }

    /** Новая картинка — загрузить вложением; остальное — как есть. */
    private suspend fun uploadIfNeeded(): ChatBackgroundSpec? {
        val bytes = localImageBytes
        if (spec.type != ChatBackgroundSpec.TYPE_IMAGE || bytes == null) return spec
        return runCatching { vm.api.uploadAttachmentBytes(bytes, "background.jpg", "image/jpeg") }
            .onFailure { app.toast(apiErrorText(context, it)) }.getOrNull()
            ?.let { att -> spec.copy(attachmentId = att.id).also { spec = it; localImageBytes = null } }
    }

    private fun apply() {
        if (busy) return
        if (spec.type == ChatBackgroundSpec.TYPE_IMAGE && spec.attachmentId == null && localImageBytes == null) { pickImage(); return }
        busy = true
        launch {
            val s = uploadIfNeeded()
            if (s != null) {
                val r = if (forAll && chatId != null) runCatching { vm.api.setChatWallpaper(chatId, s.toJson()) } else vm.setBackground(chatId, s)
                r.onSuccess { app.toast(string(R.string.bg_applied)); close() }.onFailure { app.toast(apiErrorText(context, it)) }
            }
            busy = false
        }
    }

    private fun reset() {
        launch {
            val r = if (forAll && chatId != null) runCatching { vm.api.resetChatWallpaper(chatId) } else vm.resetBackground(chatId)
            r.onFailure { app.toast(apiErrorText(context, it)) }; close()
        }
    }

    /** Отправить фон в этот чат: карточка с «Применить»; картинка — копией, вложением сообщения. */
    private fun share() {
        val id = chatId ?: return
        if (busy) return
        busy = true
        launch {
            try {
                var s = spec
                var attachments: List<String>? = null
                if (s.type == ChatBackgroundSpec.TYPE_IMAGE) {
                    val bytes = localImageBytes ?: s.attachmentId?.let { aid ->
                        Images.load(context, "/api/attachments/$aid/content?variant=original", true, null, maxSide = 2048)
                            ?.let { b -> ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray() }
                    } ?: run { app.toast(string(R.string.common_error_generic)); return@launch }
                    val copy = vm.api.uploadAttachmentBytes(bytes, "background.jpg", "image/jpeg")
                    s = s.copy(attachmentId = copy.id)
                    attachments = listOf(copy.id)
                }
                vm.api.sendMessage(id, ChatBackgroundSpec.shareText(s), attachments, null)
                app.toast(string(R.string.bg_shared))
            } catch (e: Exception) {
                app.toast(apiErrorText(context, e))
            } finally {
                busy = false
            }
        }
    }
}
