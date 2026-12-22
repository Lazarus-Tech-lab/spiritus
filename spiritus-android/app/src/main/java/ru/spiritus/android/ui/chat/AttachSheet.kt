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
import ru.spiritus.android.ui.loadRecentMedia
import ru.spiritus.android.ui.loadThumbnail

/** Что делать из галереи — решает экран чата (камера, системный выбор, файлы, отправка выбранного). */
interface AttachActions {
    fun camera()
    fun systemPicker()
    fun files()
    fun confirm(uris: List<Uri>)
    fun requestMedia(onDone: () -> Unit)
}

/**
 * Своя галерея вложений (перенос `AttachGallerySheet`, #253/#261): сетка последних фото/видео,
 * первая ячейка — камера, выбор нескольких с номерами, частичный доступ Android 14 («выбрать ещё»).
 * Без доступа — кнопка «Разрешить» и системный выбор.
 */
@SuppressLint("ViewConstructor")
class AttachSheet(context: Context, private val scope: CoroutineScope, private val actions: AttachActions) : Sheet(context) {
    private val selected = ArrayList<Uri>()
    private var media: List<GalleryItem> = emptyList()
    private lateinit var grid: RecyclerView
    private lateinit var bottom: LinearLayout
    private lateinit var noAccess: LinearLayout
    private lateinit var partial: LinearLayout
    private val adapter = GridAdapter()

    override fun buildBody(column: LinearLayout) {
        partial = column.hbox {
            setPadding(22.dp, 0, 12.dp, 4.dp)
            text(context.getString(R.string.attach_partial_access), Type.Subtitle) { weight = 1f; setTextColor(Theme.palette.muted) }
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
        grid = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 3)
            adapter = this@AttachSheet.adapter
            setPadding(8.dp, 0, 8.dp, 0)
            clipToPadding = false
            itemAnimator = null
        }
        val h = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
        column.addView(grid, LinearLayout.LayoutParams(MATCH, h))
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
            media = withContext(Dispatchers.IO) { runCatching { loadRecentMedia(context) }.getOrDefault(emptyList()) }
            adapter.notifyDataSetChanged()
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
                .also { it.layoutParams = LinearLayout.LayoutParams(0, 48.dp, 1f) }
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
            h.image.setImageDrawable(null)
            h.root.background = roundRect(p.surf, 6f.dp)
            h.image.tag = item.uri
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { runCatching { loadThumbnail(context, item.uri) }.getOrNull() }
                if (h.image.tag == item.uri) h.image.setImageBitmap(bmp)
            }
            val order = selected.indexOf(item.uri)
            h.badge.visibility = View.VISIBLE
            h.badge.text = if (order >= 0) (order + 1).toString() else ""
            h.badge.background = if (order >= 0) oval(p.accent) else roundRect(0x40000000, 12f.dp, 0xFFFFFFFF.toInt(), 2.dp)
            h.badge.setTextColor(p.onAccent)
            h.duration.visibility = if (item.isVideo) View.VISIBLE else View.GONE
            h.duration.text = formatGalleryDuration(item.durationMs)
            h.root.setOnClickListener {
                if (order >= 0) selected.remove(item.uri) else selected.add(item.uri)
                notifyItemRangeChanged(1, media.size)
                renderBottom()
            }
        }
    }
}
