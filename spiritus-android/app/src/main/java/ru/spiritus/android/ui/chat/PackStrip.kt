package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView

/**
 * #497: горизонтальная полоса иконок паков/категорий для быстрой навигации по панели.
 * Иконка — эмодзи (текст) либо обложка (ImageView, её грузит [Item.bindCover] через общий кэш стикеров).
 * Жесты: см. [dispatchTouchEvent]; у левого края свайп вправо уходит родителю (вкладки панели, #488).
 */
class PackStrip(context: Context) : HorizontalScrollView(context) {
    class Item(val description: String, val emoji: String? = null, val bindCover: ((ImageView) -> Unit)? = null)

    private val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(8.dp, 2.dp, 8.dp, 2.dp) }
    private var views: List<View> = emptyList()

    private var downX = 0f
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop

    /**
     * Как NestedScrollableHost: пока полоса может прокручиваться в сторону жеста — родительский пейджер
     * (вкладки панели) и Navigator его не перехватывают; у края — жест уходит родителю.
     */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = e.x
                parent?.requestDisallowInterceptTouchEvent(canScrollHorizontally(-1) || canScrollHorizontally(1))
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val dx = e.x - downX
                if (kotlin.math.abs(dx) > slop) {
                    // палец вправо (dx>0) прокручивает содержимое назад (-1)
                    val can = canScrollHorizontally(if (dx > 0) -1 else 1)
                    parent?.requestDisallowInterceptTouchEvent(can)
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    init { isHorizontalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(row) }

    fun setItems(items: List<Item>, onTap: (Int) -> Unit) {
        row.removeAllViews()
        views = items.mapIndexed { i, item ->
            val v: View = if (item.bindCover != null) ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(5.dp, 5.dp, 5.dp, 5.dp)
                item.bindCover.invoke(this)
            } else context.textView(item.emoji ?: "", Type.Body).apply { textSize = 20f; gravity = Gravity.CENTER }
            v.contentDescription = item.description
            v.setOnClickListener { onTap(i) }
            row.addView(v, LinearLayout.LayoutParams(36.dp, 36.dp).apply { marginEnd = 4.dp })
            v
        }
        mark(0)
    }

    /** Подсветить активную иконку и довезти полосу до неё. */
    fun mark(cur: Int) {
        val p = Theme.palette
        views.forEachIndexed { i, v -> v.background = rippleBg(if (i == cur) roundRect(p.soft, 18f.dp) else null, 18f.dp) }
        views.getOrNull(cur)?.let { v -> post { smoothScrollTo((v.left - 24.dp).coerceAtLeast(0), 0) } }
    }
}
