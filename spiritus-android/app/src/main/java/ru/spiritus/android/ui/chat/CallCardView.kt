package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.data.CallInfo
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha
/** #584: вид итога звонка в ленте. */
enum class CallCardKind { INCOMING, OUTGOING, MISSED, DECLINED, FAILED }

/** Чистая логика: какой карточкой показать итог звонка (получателю отменённый звонок — пропущенный, #522). */
fun callCardKind(info: CallInfo, own: Boolean): CallCardKind = when (info.reason?.uppercase()) {
    "MISSED" -> CallCardKind.MISSED
    "CANCELLED" -> if (own) CallCardKind.OUTGOING else CallCardKind.MISSED
    "DECLINED" -> CallCardKind.DECLINED
    "FAILED", "BUSY" -> CallCardKind.FAILED
    else -> if (own) CallCardKind.OUTGOING else CallCardKind.INCOMING
}

/** Карточка звонка в стиле Telegram: иконка, заголовок, «время · длительность», «перезвонить» справа; тап — перезвон. */
class CallCardView(context: Context) : LinearLayout(context) {
    private val icon = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE }
    val title: TextView = context.textView(null, Type.Body)
    val subtitle: TextView = context.textView(null, Type.Caption)
    val callBack = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setImageResource(R.drawable.ic_call)
        contentDescription = context.getString(R.string.call_msg_callback)
    }
    var kind: CallCardKind = CallCardKind.OUTGOING
        private set

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(2.dp, 4.dp, 2.dp, 4.dp)
        addView(icon, LayoutParams(28.dp, 28.dp).apply { marginEnd = 10.dp })
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(title, LayoutParams(WRAP, WRAP))
        col.addView(subtitle, LayoutParams(WRAP, WRAP))
        addView(col, LayoutParams(0, WRAP, 1f))
        addView(callBack, LayoutParams(24.dp, 24.dp).apply { marginStart = 12.dp })
        // Касания не перехватываем: тап/удержание обрабатывает GestureDetector пузыря (MessageView).
    }

    fun bind(info: CallInfo, own: Boolean, titleText: String, subtitleText: String, fg: Int, danger: Int) {
        kind = callCardKind(info, own)
        val main = if (kind == CallCardKind.MISSED) danger else fg // пропущенный — красным
        title.text = titleText
        title.setTextColor(main)
        subtitle.text = subtitleText
        subtitle.setTextColor(withAlpha(fg, 0.7f))
        icon.setImageResource(if (info.video) R.drawable.ic_videocam else R.drawable.ic_call)
        icon.setColorFilter(main)
        callBack.setImageResource(if (info.video) R.drawable.ic_videocam else R.drawable.ic_call) // #598: перезвон тем же видом
        callBack.setColorFilter(fg)
        contentDescription = "$titleText, $subtitleText"
        visibility = View.VISIBLE
    }
}
