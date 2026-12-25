package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretCrypto
import ru.spiritus.android.core.StyleKind
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.formatChatListTime
import ru.spiritus.android.ui.formatFileSize
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.emptyState
import ru.spiritus.android.ui.kit.progress
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.typefaceFor
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.loadRemote
import ru.spiritus.android.ui.localeOf

/**
 * Вложения чата (макет §2.10: «Медиа / Файлы / Ссылки»): сетка медиа 3×N, список файлов и ссылок.
 * Используется в профиле собеседника, «О чате» и правой панели планшета. Без DIRECT-чата
 * (профиль человека, с которым ещё нет переписки) показывает пустое состояние.
 */
@SuppressLint("ViewConstructor")
class ChatMediaPane(
    context: Context,
    private val vm: MainViewModel,
    private val scope: CoroutineScope,
    private val onOpenImage: (AttachmentResponse, List<AttachmentResponse>) -> Unit,
    private val onOpenFile: (AttachmentResponse) -> Unit,
) : LinearLayout(context) {
    enum class Tab(val type: String, val label: Int) { MEDIA("MEDIA", R.string.redesign_media_tab), FILES("DOCUMENTS", R.string.redesign_files_tab), LINKS("LINKS", R.string.redesign_links_tab) }

    private var chatId: String? = null
    var secretKey: ByteArray? = null
    private var tab = Tab.MEDIA
    private val tabs = LinearLayout(context).apply { orientation = HORIZONTAL }
    /** #330: вкладки листаются свайпом по содержимому (горизонтальный жест; вертикальный — прокрутка профиля). */
    private val body = SwipeFrame(context)
    private var job: Job? = null

    init {
        orientation = VERTICAL
        addView(tabs, LayoutParams(MATCH, WRAP))
        addView(View(context).apply { setBackgroundColor(Theme.palette.line) }, LayoutParams(MATCH, 1))
        // #582: тело тянется до низа (в ScrollView с fillViewport), пустое состояние — по центру; свайп работает на всей высоте
        addView(body, LayoutParams(MATCH, 0, 1f))
        renderTabs()
    }

    fun setChat(id: String?) {
        if (id == chatId && body.childCount > 0) return
        chatId = id
        load()
    }

    private fun renderTabs() {
        tabs.removeAllViews()
        val p = Theme.palette
        for (t in Tab.entries) {
            val col = context.vbox {
                gravity = Gravity.CENTER
                text(context.getString(t.label), Type.Strong) {
                    gravity = Gravity.CENTER
                    minHeight = 37.dp
                    setTextColor(if (t == tab) p.link else p.muted)
                }
                addView(View(context).apply { background = if (t == tab) roundRect(p.brand, floatArrayOf(3f.dp, 3f.dp, 3f.dp, 3f.dp, 0f, 0f, 0f, 0f)) else null }, LayoutParams(MATCH, 3.dp))
                clickable { selectTab(t) }
            }
            tabs.addView(col, LayoutParams(0, WRAP, 1f))
        }
    }

    private fun selectTab(t: Tab) {
        if (t == tab) return
        tab = t; renderTabs(); load()
    }

    /** Соседняя вкладка: +1 — следующая, -1 — предыдущая; null — край. */
    private fun neighbour(dir: Int): Tab? = Tab.entries.getOrNull(tab.ordinal + dir)

    private inner class SwipeFrame(context: Context) : FrameLayout(context), ru.spiritus.android.ui.kit.HorizontalSwipeOwner {
        /** #488: на 2-й/3-й вкладке жест вправо листает назад; на первой его берёт Navigator. */
        override fun ownsSwipeRight(): Boolean = tab.ordinal > 0

        private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var velocity: android.view.VelocityTracker? = null

        override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; dragging = false
                    velocity?.recycle(); velocity = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    velocity?.addMovement(e)
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    // #488: на первой вкладке вправо не перехватываем — свайп назад берёт Navigator
                    if (dx > 0 && tab.ordinal == 0) return false
                    if (kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                        dragging = true; downX = e.rawX
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }
            }
            return false
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
            if (!dragging) {
                // #582: пустая область (нет дочернего, взявшего касание) — жест начинается здесь, а не уходит в ScrollView
                when (e.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = e.rawX; downY = e.rawY
                        velocity?.recycle(); velocity = android.view.VelocityTracker.obtain().also { it.addMovement(e) }
                        return true
                    }
                    android.view.MotionEvent.ACTION_MOVE -> {
                        velocity?.addMovement(e)
                        val mx = e.rawX - downX; val my = e.rawY - downY
                        if (mx > 0 && tab.ordinal == 0) return false
                        if (kotlin.math.abs(mx) > slop && kotlin.math.abs(mx) > kotlin.math.abs(my) * 1.5f) {
                            dragging = true; downX = e.rawX
                            parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        return true
                    }
                    else -> return super.onTouchEvent(e)
                }
            }
            velocity?.addMovement(e)
            val dx = e.rawX - downX
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    // у края — сопротивление
                    translationX = if (neighbour(if (dx < 0) 1 else -1) == null) dx / 4f else dx
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    velocity?.computeCurrentVelocity(1000)
                    val vx = velocity?.xVelocity ?: 0f
                    velocity?.recycle(); velocity = null
                    val dir = if (dx < 0) 1 else -1
                    val next = neighbour(dir)
                    val go = e.actionMasked == android.view.MotionEvent.ACTION_UP && next != null &&
                        (kotlin.math.abs(dx) > width / 5f || kotlin.math.abs(vx) > 1000f && kotlin.math.sign(vx) == -dir.toFloat())
                    if (!go) { animate().translationX(0f).setDuration(160).start(); return true }
                    animate().translationX(-dir * width.toFloat()).setDuration(140).withEndAction {
                        selectTab(next!!)
                        translationX = dir * width.toFloat()
                        animate().translationX(0f).setDuration(180).start()
                    }.start()
                }
            }
            return true
        }
    }

    private fun load() {
        job?.cancel()
        body.removeAllViews()
        val id = chatId
        if (id == null) { empty(); Theme.apply(body); return }
        body.addView(context.progress(), FrameLayout.LayoutParams(36.dp, 36.dp, Gravity.CENTER).apply { topMargin = 24.dp; bottomMargin = 24.dp })
        job = scope.launch {
            val msgs = runCatching { vm.api.history(id, type = tab.type, limit = 100) }.getOrDefault(emptyList()).filter { !it.deleted }
            body.removeAllViews()
            when (tab) {
                Tab.MEDIA -> renderMedia(msgs)
                Tab.FILES -> renderFiles(msgs)
                Tab.LINKS -> renderLinks(msgs)
            }
            Theme.apply(body)
        }
    }

    private fun empty() = body.addView(context.emptyState(context.getString(R.string.profile_media_empty)), FrameLayout.LayoutParams(MATCH, MATCH))

    private fun renderMedia(msgs: List<MessageResponse>) {
        val atts = msgs.asReversed().flatMap { m -> m.attachments.filter { (it.isImage || it.isVideo) && !it.isSticker && it.kind != "VIDEO_MESSAGE" } }
        if (atts.isEmpty()) { empty(); return }
        // #355: квадратные ячейки по 1/3 фактической ширины (раньше ширина бралась до вёрстки — от экрана, и в профиле
        // с отступами помещалось 2 колонки).
        val grid = SquareGrid(context, columns = 3, gap = 4.dp)
        val cell = ((width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - 16.dp) / 3 // только для размера миниатюры
        val images = atts.filter { it.isImage }
        for (a in atts) {
            val iv = ImageView(context).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = roundRect(Theme.palette.surf, 8f.dp)
                clipToOutline = true
                loadRemote(scope, "/api/attachments/${a.id}/content?variant=thumb", true,
                    secretKey?.let { k -> { d: ByteArray -> SecretCrypto.decryptFile(k, d) } }, maxSide = cell)
                contentDescription = context.getString(if (a.isVideo) R.string.chat_preview_video else R.string.chat_preview_photo)
                setOnClickListener { if (a.isImage) onOpenImage(a, images) else onOpenFile(a) }
            }
            val box = FrameLayout(context)
            box.addView(iv, FrameLayout.LayoutParams(MATCH, MATCH))
            if (a.isVideo) box.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_play); imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            }, FrameLayout.LayoutParams(28.dp, 28.dp, Gravity.CENTER))
            grid.addView(box)
        }
        body.addView(grid, FrameLayout.LayoutParams(MATCH, WRAP).apply { setMargins(4.dp, 8.dp, 4.dp, 8.dp) })
    }

    private fun renderFiles(msgs: List<MessageResponse>) {
        val atts = msgs.asReversed().flatMap { m -> m.attachments.filter { !it.isImage && !it.isVideo && !it.isSticker && !it.isAudio }.map { it to m } }
        if (atts.isEmpty()) { empty(); return }
        val col = context.vbox { setPadding(8.dp, 4.dp, 8.dp, 8.dp) }
        val locale = localeOf(context)
        for ((a, m) in atts) col.addView(item(a.fileName.ifBlank { context.getString(R.string.chat_attachment) },
            formatFileSize(a.sizeBytes) + " · " + formatChatListTime(m.createdAt, locale)) { onOpenFile(a) })
        body.addView(col)
    }

    private fun renderLinks(msgs: List<MessageResponse>) {
        val locale = localeOf(context)
        val links = msgs.asReversed().flatMap { m ->
            TextStyles.parse(m.body.orEmpty()).spans.filter { it.kind == StyleKind.LINK && it.url != null }.map { it.url!! to m }
        }.distinctBy { it.first }
        if (links.isEmpty()) { empty(); return }
        val col = context.vbox { setPadding(8.dp, 4.dp, 8.dp, 8.dp) }
        for ((url, m) in links) {
            val host = runCatching { Uri.parse(url).host }.getOrNull() ?: url
            col.addView(item(url, host + " · " + formatChatListTime(m.createdAt, locale)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            })
        }
        body.addView(col)
    }

    /** Строка файла/ссылки: 15/600 + 13 muted (макет §2.10). */
    private fun item(title: String, meta: String, onClick: () -> Unit): View = context.vbox {
        setPadding(8.dp, 8.dp, 8.dp, 8.dp)
        text(title, Type.Menu) { singleLine(); typeface = typefaceFor(600) }
        text(meta, Type.Subtitle) { color { it.muted }; singleLine() }
        clickable(10f.dp) { onClick() }
    }

}

/** #355: сетка квадратов — [columns] в ряд по фактической ширине, промежуток [gap]. */
class SquareGrid(context: android.content.Context, private val columns: Int, private val gap: Int) : android.view.ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val cell = ((w - gap * (columns - 1)) / columns).coerceAtLeast(0)
        val spec = MeasureSpec.makeMeasureSpec(cell, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(spec, spec)
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(w, if (rows == 0) 0 else rows * cell + (rows - 1) * gap)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cell = ((r - l - gap * (columns - 1)) / columns).coerceAtLeast(0)
        for (i in 0 until childCount) {
            val x = (i % columns) * (cell + gap); val y = (i / columns) * (cell + gap)
            getChildAt(i).layout(x, y, x + cell, y + cell)
        }
    }
}

