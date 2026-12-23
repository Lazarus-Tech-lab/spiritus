package ru.spiritus.android.ui.profile

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.UserPhotoResponse
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Images
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.chat.ZoomImageView
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.Overlay
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.confirm
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.Sheet
import ru.spiritus.android.ui.kit.textView
import kotlin.math.abs

/**
 * #331: просмотр фото профиля с листанием до прошлых (первое — текущее). Свой профиль ([own]) — меню
 * «Сделать основным» / «Удалить» и «Изменить фото»; после изменения — [onChanged] (перечитать профиль).
 */
@SuppressLint("ViewConstructor")
class PhotoHistoryViewer(
    context: Context,
    private val screen: AppScreen,
    photos: List<UserPhotoResponse>,
    private val own: Boolean,
    private val onEdit: () -> Unit,
    private val onChanged: () -> Unit,
) : Overlay(context) {
    private val list = photos.toMutableList()
    private var index = 0
    private lateinit var counter: TextView
    private lateinit var pager: RecyclerView
    private lateinit var topBar: View
    /** #365: тап по фото — спрятать панель и системные полосы. */
    private val chrome by lazy { ru.spiritus.android.ui.chat.ViewerChrome(pager) { listOf(topBar) } }

    override fun buildContent(): View {
        val root = DismissFrame(context).apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        pager = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = Pages()
            PagerSnapHelper().attachToRecyclerView(this)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state != RecyclerView.SCROLL_STATE_IDLE) return
                    val p = (rv.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition()
                    if (p >= 0) { index = p; renderCounter() }
                }
            })
        }
        root.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))
        val top = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0x66000000)
            insetsPadding(top = true)
        }
        top.addView(icon(R.drawable.ic_close, R.string.common_close) { dismiss() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        counter = context.textView("", Type.RowTitle).apply { setTextColor(0xFFFFFFFF.toInt()) }
        top.addView(counter, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (own) top.addView(icon(R.drawable.ic_more, R.string.photos_actions) { menu() }, LinearLayout.LayoutParams(48.dp, 48.dp))
        root.addView(top, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP))
        topBar = top
        renderCounter()
        return root
    }

    override fun contentParams() = FrameLayout.LayoutParams(MATCH, MATCH)

    private fun renderCounter() {
        counter.text = if (list.size > 1) context.getString(R.string.photos_counter, index + 1, list.size)
            else context.getString(R.string.photos_title)
    }

    private fun icon(res: Int, desc: Int, onClick: (View) -> Unit) = ImageView(context).apply {
        setImageResource(res); scaleType = ImageView.ScaleType.CENTER
        imageTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
        contentDescription = context.getString(desc)
        setOnClickListener { onClick(it) }
    }

    private fun menu() {
        val photo = list.getOrNull(index) ?: return
        val items = ArrayList<MenuItem>()
        items += MenuItem(context.getString(R.string.photos_change), R.drawable.ic_edit) { dismiss(); onEdit() }
        if (index > 0) items += MenuItem(context.getString(R.string.photos_set_main), R.drawable.ic_image) { act { screen.vm.api.setMainPhoto(photo.id) } }
        items += MenuItem(context.getString(R.string.photos_delete), R.drawable.ic_trash, danger = true) {
            screen.app.overlays.confirm(context, context.getString(R.string.photos_delete_confirm), null, context.getString(R.string.common_delete), danger = true) {
                act { screen.vm.api.deletePhoto(photo.id) }
            }
        }
        screen.app.overlays.show(Sheet(context, null, items))
    }

    private fun act(block: suspend () -> Unit) {
        screen.scope.launch {
            runCatching { block() }
                .onSuccess { onChanged(); dismiss() }
                .onFailure { screen.app.toast(apiErrorText(context, it)) }
        }
    }

    private inner class Pages : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val box = FrameLayout(context).apply { layoutParams = RecyclerView.LayoutParams(parent.width.coerceAtLeast(1), MATCH) }
            box.addView(ZoomImageView(context).apply { onSingleTap = { chrome.toggle() } }, FrameLayout.LayoutParams(MATCH, MATCH))
            box.addView(ProgressBar(context).apply { indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt()) },
                FrameLayout.LayoutParams(40.dp, 40.dp, Gravity.CENTER))
            return object : RecyclerView.ViewHolder(box) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val box = h.itemView as FrameLayout
            (box.layoutParams as RecyclerView.LayoutParams).width = pager.width.coerceAtLeast(1)
            val iv = box.getChildAt(0) as ZoomImageView
            val spinner = box.getChildAt(1)
            iv.reset(); iv.setImageDrawable(null)
            spinner.visibility = View.VISIBLE
            val url = list[position].url
            iv.tag = url
            screen.scope.launch {
                val bmp = Images.load(context, url, true, null, maxSide = 2048)
                if (iv.tag != url) return@launch
                spinner.visibility = View.GONE
                if (bmp != null) iv.setImageBitmap(bmp)
            }
        }
    }

    /** Свайп вниз по незумленному фото закрывает просмотр (как в MediaViewer). */
    private inner class DismissFrame(context: Context) : FrameLayout(context) {
        override fun onDetachedFromWindow() { chrome.restore(); super.onDetachedFromWindow() } // #365
        private var y0 = 0f; private var x0 = 0f; private var dragging = false
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            val zoomed = (pager.findViewHolderForAdapterPosition(index)?.itemView as? FrameLayout)?.getChildAt(0)?.let { (it as ZoomImageView).zoomed } ?: false
            if (zoomed) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; x0 = e.rawX; dragging = false }
                MotionEvent.ACTION_MOVE -> if (abs(e.rawY - y0) > 24.dp && abs(e.rawY - y0) > abs(e.rawX - x0) * 1.5f) { dragging = true; return true }
            }
            return false
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (!dragging) return super.onTouchEvent(e)
            val dy = e.rawY - y0 // #345: закрывается свайпом и вниз, и вверх
            when (e.actionMasked) {
                MotionEvent.ACTION_MOVE -> { pager.translationY = dy; alpha = 1f - (abs(dy) / height).coerceIn(0f, 0.6f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    if (abs(dy) > 120.dp) dismiss() else { pager.animate().translationY(0f).setDuration(150).start(); animate().alpha(1f).setDuration(150).start() }
                }
            }
            return true
        }
    }
}

/** #331: открыть историю фото пользователя; пусто — ничего (или [onEmpty]). */
fun AppScreen.showPhotoHistory(userId: String, own: Boolean, onEdit: () -> Unit = {}, onEmpty: () -> Unit = {}) {
    launch {
        val photos = runCatching { vm.api.userPhotos(userId) }.getOrElse { app.toast(apiErrorText(context, it)); return@launch }
        if (photos.isEmpty()) { onEmpty(); return@launch }
        app.overlays.show(PhotoHistoryViewer(context, this@showPhotoHistory, photos, own, onEdit) { launch { vm.refreshProfile() } })
    }
}
