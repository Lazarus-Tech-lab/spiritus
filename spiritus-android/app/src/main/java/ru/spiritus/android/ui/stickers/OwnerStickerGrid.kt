package ru.spiritus.android.ui.stickers

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.R
import ru.spiritus.android.data.StickerResponse
import ru.spiritus.android.ui.MainViewModel
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.oval
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect

/** Квадратная ячейка сетки. */
private class SquareCell(context: Context) : FrameLayout(context) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

/**
 * Сетка стикеров своего пака (#603): 4 в ряд, перетаскивание во все стороны (долгое нажатие),
 * режим выбора с галочками. Порядок меняется оптимистично; [onOrder] вызывается после отпускания.
 */
internal class OwnerStickerGrid(
    private val context: Context,
    private val scope: CoroutineScope,
    private val vm: MainViewModel,
    private val packId: String,
    stickers: List<StickerResponse>,
    private val isSelected: (String) -> Boolean,
    private val selecting: () -> Boolean,
    private val onTap: (StickerResponse) -> Unit,
    private val onLongStart: (StickerResponse) -> Unit,
    private val onOrder: (List<String>) -> Unit,
    private val onIdle: () -> Unit,
) {
    /** Идёт перетаскивание — список с сервера в это время не применяем. */
    var dragging = false
        private set
    private var moved = false
    private val items = stickers.toMutableList()
    private var startOrder = items.map { it.id }
    val view: RecyclerView = RecyclerView(context)

    private class Holder(val cell: FrameLayout, val image: ImageView, val check: ImageView) : RecyclerView.ViewHolder(cell)

    init {
        view.layoutManager = GridLayoutManager(context, 4)
        view.isNestedScrollingEnabled = false
        view.overScrollMode = View.OVER_SCROLL_NEVER
        view.adapter = object : RecyclerView.Adapter<Holder>() {
            override fun getItemCount() = items.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
                val cell = SquareCell(parent.context)
                cell.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                val image = ImageView(parent.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(4.dp, 4.dp, 4.dp, 4.dp) }
                cell.addView(image, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(3.dp, 3.dp, 3.dp, 3.dp) })
                val check = ImageView(parent.context).apply { scaleType = ImageView.ScaleType.CENTER; setImageResource(R.drawable.ic_check) }
                cell.addView(check, FrameLayout.LayoutParams(22.dp, 22.dp, android.view.Gravity.TOP or android.view.Gravity.END).apply { setMargins(0, 6.dp, 6.dp, 0) })
                return Holder(cell, image, check)
            }
            override fun onBindViewHolder(h: Holder, position: Int) {
                val s = items[position]
                h.image.background = rippleBg(roundRect(Theme.palette.surf, 14f.dp), 14f.dp)
                h.image.contentDescription = s.emoji ?: context.getString(R.string.chat_preview_sticker)
                h.image.bindSticker(scope, vm, packId, s.id, s.rev)
                h.cell.setOnClickListener { items.getOrNull(h.bindingAdapterPosition)?.let(onTap) }
                paint(h, s)
            }
        }
        val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0,
        ) {
            override fun isLongPressDragEnabled() = true
            override fun onMove(r: RecyclerView, v: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder): Boolean {
                val a = v.bindingAdapterPosition; val b = t.bindingAdapterPosition
                if (a < 0 || b < 0) return false
                moved = true
                items.add(b, items.removeAt(a))
                r.adapter?.notifyItemMoved(a, b)
                return true
            }
            override fun onSwiped(v: RecyclerView.ViewHolder, direction: Int) {}
            override fun onSelectedChanged(v: RecyclerView.ViewHolder?, state: Int) {
                super.onSelectedChanged(v, state)
                if (state != ItemTouchHelper.ACTION_STATE_DRAG || v == null) return
                v.itemView.alpha = 0.7f
                dragging = true; moved = false
            }
            override fun clearView(r: RecyclerView, v: RecyclerView.ViewHolder) {
                super.clearView(r, v)
                v.itemView.alpha = 1f
                val wasMoved = moved
                dragging = false; moved = false
                val order = items.map { it.id }
                if (order != startOrder) {
                    // перетаскивание — только смена порядка, выбор не включаем
                    startOrder = order
                    onOrder(order)
                } else if (!wasMoved && !selecting()) {
                    // долгое нажатие без движения — режим выбора
                    items.getOrNull(v.bindingAdapterPosition)?.let(onLongStart)
                }
                onIdle()
            }
        })
        touch.attachToRecyclerView(view)
    }

    private fun paint(h: Holder, s: StickerResponse) {
        val on = isSelected(s.id)
        val sel = selecting()
        h.check.visibility = if (sel) View.VISIBLE else View.GONE
        h.check.background = oval(if (on) Theme.palette.accent else Theme.palette.soft)
        h.check.alpha = if (on) 1f else 0.6f
        if (on) h.check.setColorFilter(Theme.palette.onAccent) else h.check.clearColorFilter()
        h.image.alpha = if (sel && !on) 0.7f else 1f
    }

    /** Перерисовать отметки у видимых ячеек (без notify, чтобы не сорвать перетаскивание). */
    fun refresh() {
        for (i in 0 until view.childCount) {
            val h = view.getChildViewHolder(view.getChildAt(i)) as? Holder ?: continue
            items.getOrNull(h.bindingAdapterPosition)?.let { paint(h, it) }
        }
    }
}
