package ru.spiritus.android.ui.chat

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import ru.spiritus.android.R
import ru.spiritus.android.ui.AppPermissions
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.hbox
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.visible
import ru.spiritus.android.ui.kit.weight
import ru.spiritus.android.ui.widgets.onResumed
import ru.spiritus.android.ui.widgets.requestPermissions
import ru.spiritus.android.ui.widgets.startForResult

/**
 * Вложения (#167): сетка последних фото/видео с камерой первой ячейкой, мультивыбор с номерами,
 * «Галерея» (системный выбор) и «Файл». Доступ к медиа спрашивается при открытии; при частичном
 * доступе (Android 14) — «Выбрать ещё».
 */
@SuppressLint("ViewConstructor")
class AttachSheet(private val screen: AppScreen, private val onMedia: (List<Uri>) -> Unit, private val onFiles: (List<Uri>) -> Unit) : Sheet(screen.context) {
    private var items: List<GalleryItem> = emptyList()
    private val selected = LinkedHashSet<Uri>()
    private lateinit var notice: LinearLayout
    private lateinit var send: TextView
    private lateinit var grid: RecyclerView

    override fun buildBody(column: LinearLayout) {
        notice = column.hbox(MATCH, WRAP) { pad(20.dp, 6.dp) }
        grid = column.add(RecyclerView(context), MATCH, (context.resources.displayMetrics.heightPixels * 0.5f).toInt()) {
            layoutManager = GridLayoutManager(context, if (screen.app.isTablet) 5 else 3)
            itemAnimator = null
            adapter = Cells()
            isNestedScrollingEnabled = false
            setPadding(4.dp, 0, 4.dp, 0)
            // Сетка прокручивается внутри прокручиваемого листа.
            addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: android.view.MotionEvent): Boolean {
                    if (rv.canScrollVertically(-1) || rv.canScrollVertically(1)) rv.parent.requestDisallowInterceptTouchEvent(true)
                    return false
                }
            })
        }
        column.hbox(MATCH, WRAP) {
            pad(16.dp, 8.dp)
            button(context.getString(R.string.attach_gallery), filled = false) { systemPicker() }.weight = 1f
            button(context.getString(R.string.attach_file), filled = false) { files() }.apply { weight = 1f; margins(start = 8.dp) }
        }
        send = column.button("") { dismiss(); onMedia(selected.toList()) }
        send.margins(16.dp, 0, 16.dp, 0)
        send.visible = false
        reload()
        // Вернулись из настроек или системного выбора частичного доступа.
        screen.onResumed { if (view.isAttachedToWindow) reload() }
        // После показа листа: диалог отказа должен лечь поверх него, а не под него.
        if (!AppPermissions.hasAnyMedia(context)) column.post { ask() }
    }

    private fun ask() = context.requestPermissions(
        screen.app.overlays, AppPermissions.media(), R.string.perm_media_denied, { AppPermissions.hasAnyMedia(context) },
    ) { reload() }

    @SuppressLint("NotifyDataSetChanged")
    private fun reload() {
        val access = AppPermissions.hasAnyMedia(context)
        val partial = access && AppPermissions.hasPartialMedia(context)
        notice.removeAllViews()
        notice.visible = !access || partial
        if (notice.visible) {
            notice.text(context.getString(if (partial) R.string.attach_partial_access else R.string.attach_no_access), Type.Subtitle, 0) { weight = 1f; color { it.muted } }
            notice.text(context.getString(if (partial) R.string.attach_pick_more else R.string.attach_allow_access), Type.Strong) {
                pad(12.dp, 12.dp)
                color { it.link }
                setOnClickListener {
                    if (partial) context.startForResult(ActivityResultContracts.RequestMultiplePermissions(), AppPermissions.media().toList().toTypedArray()) { reload() } else ask()
                }
            }
        }
        screen.launch {
            items = if (access) loadRecentMedia(context) else emptyList()
            grid.adapter?.notifyDataSetChanged()
        }
    }

    private fun systemPicker() = context.startForResult(ActivityResultContracts.PickMultipleVisualMedia(10), PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) { uris ->
        if (uris.isNotEmpty()) { dismiss(); onMedia(uris) }
    }

    private fun files() = context.startForResult(ActivityResultContracts.OpenMultipleDocuments(), arrayOf("*/*")) { uris ->
        if (uris.isNotEmpty()) { dismiss(); onFiles(uris) }
    }

    private fun camera() {
        val shoot = {
            val f = File(context.cacheDir, "camera/photo_${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            context.startForResult(ActivityResultContracts.TakePicture(), uri) { ok -> if (ok) { dismiss(); onMedia(listOf(uri)) } }
        }
        val cam = arrayOf(android.Manifest.permission.CAMERA)
        context.requestPermissions(screen.app.overlays, cam, R.string.perm_camera_denied, { AppPermissions.has(context, cam[0]) }) { granted -> if (granted) shoot() }
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun toggle(uri: Uri) {
        if (!selected.remove(uri) && selected.size < 10) selected += uri
        send.visible = selected.isNotEmpty()
        send.text = context.getString(R.string.attach_send_count, selected.size)
        grid.adapter?.notifyDataSetChanged()
    }

    private inner class Cell(val frame: SquareFrame) : RecyclerView.ViewHolder(frame) {
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val badge = TextView(context).apply { includeFontPadding = false; gravity = Gravity.CENTER; textSize = 13f }
        val time = TextView(context).apply { includeFontPadding = false; textSize = 11f; setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 1f, Color.BLACK) }
        var job: Job? = null
        var uri: Uri? = null

        init {
            frame.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP).apply { setMargins(2.dp, 2.dp, 2.dp, 2.dp) }
            frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
            frame.addView(badge, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.TOP or Gravity.END).apply { setMargins(6.dp, 6.dp, 6.dp, 6.dp) })
            frame.addView(time, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(6.dp, 6.dp, 6.dp, 6.dp) })
            frame.clipRound(8f.dp)
        }
    }

    private inner class Cells : RecyclerView.Adapter<Cell>() {
        override fun getItemCount() = items.size + 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Cell(SquareFrame(context))
        override fun onBindViewHolder(h: Cell, position: Int) {
            val p = Theme.palette
            h.frame.setBackgroundColor(p.soft)
            val item = items.getOrNull(position - 1)
            if (item == null) {
                h.job?.cancel()
                h.uri = null
                h.image.setImageResource(R.drawable.ic_camera)
                h.image.scaleType = ImageView.ScaleType.CENTER
                h.image.imageTintList = android.content.res.ColorStateList.valueOf(p.link)
                h.badge.visible = false
                h.time.visible = false
                h.frame.contentDescription = context.getString(R.string.attach_camera)
                h.frame.setOnClickListener { camera() }
                return
            }
            h.image.scaleType = ImageView.ScaleType.CENTER_CROP
            h.image.imageTintList = null
            if (h.uri != item.uri) {
                h.uri = item.uri
                h.job?.cancel()
                h.image.setImageDrawable(null)
                h.job = screen.launch { withContext(Dispatchers.IO) { loadThumbnail(context, item.uri) }?.let { if (h.uri == item.uri) h.image.setImageBitmap(it) } }
            }
            val n = selected.indexOf(item.uri)
            h.badge.visible = true
            h.badge.text = if (n >= 0) "${n + 1}" else ""
            h.badge.setTextColor(p.onAccent)
            h.badge.background = if (n >= 0) oval(p.accent) else ru.spiritus.android.ui.kit.roundRect(0x40000000, 13f.dp, Color.WHITE, 2.dp)
            h.time.visible = item.isVideo
            h.time.text = if (item.durationMs > 0) formatGalleryDuration(item.durationMs) else "▶"
            h.frame.contentDescription = context.getString(if (item.isVideo) R.string.reply_kind_video else R.string.reply_kind_photo)
            h.frame.setOnClickListener { toggle(item.uri) }
        }
        override fun onViewRecycled(h: Cell) { h.job?.cancel(); h.uri = null }
    }
}
