package ru.spiritus.android.ui.chat

import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import ru.spiritus.android.ui.kit.dp
import kotlin.math.abs

/**
 * Свайп влево по сообщению — ответ (#8), как в Telegram: строка едет за пальцем до 72 dp,
 * дальше 56 dp — ответ на отпускании; строка всегда возвращается на место (ничего не удаляется).
 */
object SwipeToReply {
    fun attach(list: RecyclerView, onReply: (position: Int) -> Unit) {
        var armed = false
        val cb = object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int =
                if (vh.itemView is MessageView) makeMovementFlags(0, ItemTouchHelper.LEFT) else 0
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, b: RecyclerView.ViewHolder) = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
            // Порог «смахивания» недостижим — строка не уходит, ответ решаем сами на отпускании.
            override fun getSwipeThreshold(vh: RecyclerView.ViewHolder) = 10f
            override fun getSwipeEscapeVelocity(defaultValue: Float) = Float.MAX_VALUE

            override fun onChildDraw(c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
                val clamped = dX.coerceIn(-72f.dp, 0f)
                if (active && abs(clamped) >= 56f.dp && !armed) { armed = true; vh.itemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                if (!active && armed) { armed = false; vh.bindingAdapterPosition.takeIf { it >= 0 }?.let(onReply) }
                if (active && abs(clamped) < 56f.dp) armed = false
                super.onChildDraw(c, rv, vh, clamped, dY, state, active)
            }
        }
        ItemTouchHelper(cb).attachToRecyclerView(list)
    }
}
