package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.GalleryItem
import ru.spiritus.android.ui.formatGalleryDuration
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.GalleryBucket
import ru.spiritus.android.ui.appendPage
import ru.spiritus.android.ui.countMedia
import ru.spiritus.android.ui.loadBuckets
import ru.spiritus.android.ui.loadMediaPage
import ru.spiritus.android.ui.shouldLoadMore
import ru.spiritus.android.ui.toggleSelection
import ru.spiritus.android.ui.loadThumbnail

/** Что делать из галереи — решает экран чата (камера, системный выбор, файлы, отправка выбранного). */
interface AttachActions {
    fun camera()
    fun systemPicker()
    fun files()
    fun confirm(uris: List<Uri>)
    fun requestMedia(onDone: () -> Unit)
    /** #329: выбрать музыку (аудиофайлы — отправляются как треки). */
    fun music() {}
    /** #327: создать опрос или список (null — в этом чате нельзя, кнопки нет). */
    val poll: (() -> Unit)? get() = null
}

/**
 * Своя галерея вложений (перенос `AttachGallerySheet`, #253/#261): сетка последних фото/видео,
 * первая ячейка — камера, выбор нескольких с номерами, частичный доступ Android 14 («выбрать ещё»).
 * Без доступа — кнопка «Разрешить» и системный выбор.
 */
@SuppressLint("ViewConstructor")
class AttachSheet(context: Context, private val scope: CoroutineScope, private val actions: AttachActions) : Sheet(context) {
    private val selected = ArrayList<Uri>()
    /** #321: миниатюры галереи в памяти (~1/16 кучи) — при прокрутке и перерисовке не грузятся заново. */
    private val thumbs = object : android.util.LruCache<Uri, android.graphics.Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: Uri, value: android.graphics.Bitmap) = value.byteCount
    }
    private var media: List<GalleryItem> = emptyList()
    private var buckets: List<GalleryBucket> = emptyList()
    private var bucket: Long? = null
    private var total = 0
    private var loading = false
    private var expanded = false
    private var generation = 0
    private lateinit var folderHeader: LinearLayout
    private lateinit var folderTitle: TextView
    private lateinit var folderList: LinearLayout
    private lateinit var grid: RecyclerView
    private lateinit var bottom: LinearLayout
    private lateinit var noAccess: LinearLayout
    private lateinit var partial: LinearLayout
    private val adapter = GridAdapter()

    override fun buildBody(column: LinearLayout) {
        partial = column.hbox {
            setPadding(22.dp, 0, 12.dp, 4.dp)
            text(context.getString(R.string.attach_partial_access), Type.Subtitle) { weight = 1f; setTextColor(Theme.palette.muted) }
            // #588: повторный запрос полного доступа ко всем фото
            text(context.getString(R.string.attach_allow_all), Type.Tab) {
                setTextColor(Theme.palette.link); setPadding(8.dp, 10.dp, 8.dp, 10.dp)
                setOnClickListener { actions.requestMedia { reload() } }
            }
            text(context.getString(R.string.attach_pick_more), Type.Tab) {
                setTextColor(Theme.palette.link); setPadding(12.dp, 10.dp, 12.dp, 10.dp)
                setOnClickListener { actions.requestMedia { reload() } }
            }
        }
        noAccess = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24.dp, 24.dp, 24.dp, 24.dp)
            addView(context.textView(context.getString(R.string.attach_no_access), Type.Preview).apply { gravity = Gravity.CENTER; setTextColor(Theme.palette.muted) })
            button(context.getString(R.string.attach_allow_access)) { actions.requestMedia { reload() } }.also { (it.layoutParams as LinearLayout.LayoutParams).topMargin = 16.dp }
        }
        column.addView(noAccess, LinearLayout.LayoutParams(MATCH, WRAP))
        // #588: заголовок-выпадайка папок
        folderTitle = context.textView(context.getString(R.string.attach_all_media), Type.Section).apply { setTextColor(Theme.palette.text) }
        folderHeader = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(22.dp, 8.dp, 12.dp, 8.dp)
            addView(folderTitle, LinearLayout.LayoutParams(WRAP, WRAP))
            setOnClickListener { toggleFolders() }
        }
        column.addView(folderHeader, LinearLayout.LayoutParams(MATCH, WRAP))
        folderList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        grid = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 3)
            adapter = this@AttachSheet.adapter
            setPadding(8.dp, 0, 8.dp, 0)
            clipToPadding = false
            itemAnimator = null
        }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as GridLayoutManager
                if (shouldLoadMore(lm.findLastVisibleItemPosition(), media.size, total, loading)) loadPage()
                // #588: прокрутка вниз — лист на весь экран; у начала и вверх — обратно в половину.
                if (dy > 4.dp && !expanded) setExpanded(true)
                else if (dy < 0 && !rv.canScrollVertically(-1) && expanded) setExpanded(false)
            }
        })
        column.addView(grid, LinearLayout.LayoutParams(MATCH, collapsedHeight()))
        column.addView(folderList, LinearLayout.LayoutParams(MATCH, WRAP))
        bottom = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16.dp, 12.dp, 16.dp, 0) }
        column.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP))
        renderBottom()
        reload()
    }

    private fun reload() {
        val has = AppPermissions.hasAnyMedia(context)
        noAccess.visibility = if (has) View.GONE else View.VISIBLE
        grid.visibility = if (has) View.VISIBLE else View.GONE
        partial.visibility = if (AppPermissions.hasPartialMedia(context)) View.VISIBLE else View.GONE
        if (!has) { actions.requestMedia { reload() }; return }
        scope.launch {
            buckets = withContext(Dispatchers.IO) { runCatching { loadBuckets(context, context.getString(R.string.attach_all_media)) }.getOrDefault(emptyList()) }
            if (buckets.none { it.id == bucket }) { bucket = null; folderTitle.text = context.getString(R.string.attach_all_media) }
            folderHeader.visibility = if (buckets.size > 2) View.VISIBLE else View.GONE
            resetMedia()
        }
    }

    /** Сбрасывает сетку и грузит первую страницу текущей папки. */
    private fun resetMedia() {
        generation++
        media = emptyList(); total = 0; loading = false
        adapter.notifyDataSetChanged()
        loadPage()
    }

    /** Следующая страница (#588): offset/limit через Bundle; устаревший ответ (смена папки) отбрасывается. */
    private fun loadPage() {
        if (loading) return
        loading = true
        val gen = generation
        val b = bucket
        val offset = media.size
        scope.launch {
            val (count, page) = withContext(Dispatchers.IO) {
                val c = countMedia(context, b)
                c to runCatching { loadMediaPage(context, b, offset) }.getOrDefault(emptyList())
            }
            if (gen != generation) return@launch
            total = count
            val before = media.size
            media = appendPage(media, page)
            loading = false
            // страница пустая или без новых — дальше не грузим
            if (media.size == before) total = media.size
            adapter.notifyItemRangeInserted(before + 1, media.size - before)
        }
    }

    private fun collapsedHeight() = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()

    private fun setExpanded(on: Boolean) {
        expanded = on
        val target = if (on) (context.resources.displayMetrics.heightPixels * 0.9f).toInt() else collapsedHeight()
        val from = grid.layoutParams.height
        android.animation.ValueAnimator.ofInt(from, target).apply {
            duration = 200
            addUpdateListener { grid.layoutParams = grid.layoutParams.apply { height = it.animatedValue as Int } }
        }.start()
    }

    private fun toggleFolders() {
        val show = folderList.visibility != View.VISIBLE
        if (show) renderFolders()
        folderList.visibility = if (show) View.VISIBLE else View.GONE
        grid.visibility = if (show) View.GONE else View.VISIBLE
    }

    private fun renderFolders() {
        folderList.removeAllViews()
        val p = Theme.palette
        for (b in buckets) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(22.dp, 6.dp, 22.dp, 6.dp)
                val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true; background = roundRect(p.surf, 6f.dp) }
                b.cover?.let { uri ->
                    scope.launch {
                        val bmp = thumbs.get(uri) ?: withContext(Dispatchers.IO) { runCatching { loadThumbnail(context, uri) }.getOrNull() }?.also { thumbs.put(uri, it) }
                        cover.setImageBitmap(bmp)
                    }
                }
                addView(cover, LinearLayout.LayoutParams(48.dp, 48.dp))
                addView(context.textView(b.name, Type.Body).apply { setTextColor(p.text) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = 14.dp })
                addView(context.textView(b.count.toString(), Type.Subtitle).apply { setTextColor(p.muted) })
                setOnClickListener {
                    bucket = b.id
                    folderTitle.text = b.name
                    toggleFolders()
                    resetMedia()
                }
            }
            folderList.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun renderBottom() {
        bottom.removeAllViews()
        if (selected.isNotEmpty()) {
            bottom.button(context.getString(R.string.attach_send_count, selected.size)) { dismiss(); actions.confirm(selected.toList()) }
                .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
        } else {
            bottom.button(context.getString(R.string.attach_gallery), filled = false) { dismiss(); actions.systemPicker() }
                .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f).apply { marginEnd = 8.dp } }
            bottom.button(context.getString(R.string.attach_file), filled = false) { dismiss(); actions.files() }
                .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f).apply { marginEnd = 8.dp } }
            // #329: музыка
            bottom.button(context.getString(R.string.music_attach), filled = false) { dismiss(); actions.music() }
                .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
            // четыре кнопки — поуже поля, чтобы подписи помещались
            for (i in 0 until bottom.childCount) bottom.getChildAt(i).setPadding(6.dp, 0, 6.dp, 0)
            actions.poll?.let { openPoll ->
                (bottom.getChildAt(bottom.childCount - 1).layoutParams as LinearLayout.LayoutParams).marginEnd = 8.dp
                bottom.button(context.getString(R.string.poll_attach), filled = false) { dismiss(); openPoll() }
                    .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
            }
        }
        Theme.apply(bottom)
    }

    private class Cell(val root: FrameLayout, val image: ImageView, val badge: TextView, val duration: TextView) : RecyclerView.ViewHolder(root)

    private inner class GridAdapter : RecyclerView.Adapter<Cell>() {
        override fun getItemCount() = media.size + 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Cell {
            val size = (parent.width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels) / 3 - 4.dp
            val root = FrameLayout(context).apply { layoutParams = RecyclerView.LayoutParams(MATCH, size).apply { setMargins(2.dp, 2.dp, 2.dp, 2.dp) } }
            val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            root.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            val badge = context.textView(null, Type.Badge).apply { gravity = Gravity.CENTER }
            root.addView(badge, FrameLayout.LayoutParams(24.dp, 24.dp, Gravity.TOP or Gravity.END).apply { setMargins(6.dp, 6.dp, 6.dp, 6.dp) })
            val dur = context.textView(null, Type.Time).apply { setTextColor(0xFFFFFFFF.toInt()); setPadding(5.dp, 1.dp, 5.dp, 1.dp); background = roundRect(0x8C000000.toInt(), 6f.dp) }
            root.addView(dur, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(6.dp, 6.dp, 6.dp, 6.dp) })
            root.clipToOutline = true
            root.background = roundRect(Theme.palette.surf, 6f.dp)
            return Cell(root, image, badge, dur)
        }

        override fun onBindViewHolder(h: Cell, position: Int) {
            val p = Theme.palette
            if (position == 0) {
                h.image.setImageResource(R.drawable.ic_camera)
                h.image.scaleType = ImageView.ScaleType.CENTER
                h.image.imageTintList = android.content.res.ColorStateList.valueOf(p.link)
                h.root.background = roundRect(p.soft, 6f.dp)
                h.badge.visibility = View.GONE; h.duration.visibility = View.GONE
                h.root.contentDescription = context.getString(R.string.attach_camera)
                h.root.setOnClickListener { dismiss(); actions.camera() }
                return
            }
            val item = media[position - 1]
            h.image.scaleType = ImageView.ScaleType.CENTER_CROP
            h.image.imageTintList = null
            h.root.background = roundRect(p.surf, 6f.dp)
            // #321: миниатюра уже в ячейке — не сбрасываем; иначе из кэша или с диска.
            if (h.image.tag != item.uri || h.image.drawable == null) {
                h.image.tag = item.uri
                val cached = thumbs.get(item.uri)
                if (cached != null) h.image.setImageBitmap(cached)
                else {
                    h.image.setImageDrawable(null)
                    scope.launch {
                        val bmp = withContext(Dispatchers.IO) { runCatching { loadThumbnail(context, item.uri) }.getOrNull() }
                        if (bmp != null) thumbs.put(item.uri, bmp)
                        if (h.image.tag == item.uri) h.image.setImageBitmap(bmp)
                    }
                }
            }
            bindBadge(h, item.uri)
            h.duration.visibility = if (item.isVideo) View.VISIBLE else View.GONE
            h.duration.text = formatGalleryDuration(item.durationMs)
            h.root.setOnClickListener {
                // Порядок — на момент тапа (а не при bind), меняются только номера выбора.
                val next = toggleSelection(selected, item.uri)
                selected.clear(); selected.addAll(next)
                notifyItemRangeChanged(1, media.size, BADGE)
                renderBottom()
            }
        }

        /** #321: смена выбора — только номер в кружке, без перерисовки миниатюр. */
        override fun onBindViewHolder(h: Cell, position: Int, payloads: MutableList<Any>) {
            if (position > 0 && payloads.isNotEmpty() && payloads.all { it == BADGE }) bindBadge(h, media[position - 1].uri)
            else onBindViewHolder(h, position)
        }

        private fun bindBadge(h: Cell, uri: Uri) {
            val p = Theme.palette
            val order = selected.indexOf(uri)
            h.badge.visibility = View.VISIBLE
            h.badge.text = if (order >= 0) (order + 1).toString() else ""
            h.badge.background = if (order >= 0) oval(p.accent) else roundRect(0x40000000, 12f.dp, 0xFFFFFFFF.toInt(), 2.dp)
            h.badge.setTextColor(p.onAccent)
        }
    }
}

/** Payload смены выбора в сетке медиа (#321). */
private const val BADGE = "badge"
