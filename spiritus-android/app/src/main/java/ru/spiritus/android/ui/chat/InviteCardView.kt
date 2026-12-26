package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.data.InviteInfo
import ru.spiritus.android.ui.InviteCardModel
import ru.spiritus.android.ui.inviteCardModel
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.widgets.AvatarView

/**
 * #572: карточка-приглашение в группу/канал внутри пузыря: аватар, «Приглашение в канал/группу», название;
 * адресату с PENDING — «Подписаться»/«Вступить» и «Отклонить», иначе строка статуса.
 */
class InviteCardView(context: Context) : LinearLayout(context) {
    private val avatar = AvatarView(context, 44.dp)
    val typeLabel: TextView = context.textView(null, Type.Caption)
    val title: TextView = context.textView(null, Type.Body).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
    val status: TextView = context.textView(null, Type.Caption)
    private val buttons = LinearLayout(context).apply { orientation = HORIZONTAL }
    val accept: TextView = context.textView(null, Type.Tab).apply { gravity = Gravity.CENTER; minHeight = 36.dp }
    val decline: TextView = context.textView(null, Type.Tab).apply { gravity = Gravity.CENTER; minHeight = 36.dp }

    /** Второй аргумент — «запрос завершён»: снимает блокировку кнопок, если карточка всё ещё та же. */
    var onAccept: ((InviteInfo, () -> Unit) -> Unit)? = null
    var onDecline: ((InviteInfo, () -> Unit) -> Unit)? = null
    private var info: InviteInfo? = null
    var model: InviteCardModel? = null
        private set

    init {
        orientation = VERTICAL
        setPadding(2.dp, 4.dp, 2.dp, 4.dp)
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(avatar, LayoutParams(44.dp, 44.dp).apply { marginEnd = 10.dp })
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(typeLabel, LayoutParams(WRAP, WRAP))
        col.addView(title, LayoutParams(WRAP, WRAP))
        head.addView(col, LayoutParams(0, WRAP, 1f))
        addView(head, LayoutParams(LayoutParams.MATCH_PARENT, WRAP))
        buttons.addView(accept, LayoutParams(0, WRAP, 1f).apply { marginEnd = 6.dp })
        buttons.addView(decline, LayoutParams(0, WRAP, 1f))
        addView(buttons, LayoutParams(LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = 8.dp })
        addView(status, LayoutParams(WRAP, WRAP).apply { topMargin = 6.dp })
        accept.isClickable = true
        decline.isClickable = true
        // isEnabled не мешает performClick (доступность, двойной тап) — проверяем явно.
        accept.setOnClickListener { if (accept.isEnabled) info?.let { i -> busy(true); onAccept?.invoke(i) { if (info == i) busy(false) } } }
        decline.setOnClickListener { if (decline.isEnabled) info?.let { i -> busy(true); onDecline?.invoke(i) { if (info == i) busy(false) } } }
    }

    /** Пока запрос идёт — кнопки неактивны (повторное нажатие не шлёт второй запрос). */
    fun busy(on: Boolean) {
        accept.isEnabled = !on; decline.isEnabled = !on
        accept.alpha = if (on) 0.5f else 1f; decline.alpha = if (on) 0.5f else 1f
    }

    fun bind(info: InviteInfo, selfId: String?, fg: Int, avatarUrl: String?, scope: CoroutineScope) {
        val p = Theme.palette
        val changed = this.info != info
        this.info = info
        val m = inviteCardModel(info, selfId)
        model = m
        if (changed) busy(false)
        val name = info.title?.takeIf { it.isNotBlank() } ?: "—"
        avatar.set(name, info.chatId, avatarUrl, scope)
        typeLabel.text = buildString {
            append(context.getString(m.typeLabel))
            if (m.asAdmin) append(" · ").append(context.getString(ru.spiritus.android.R.string.invite_as_admin))
        }
        typeLabel.setTextColor(withAlpha(fg, 0.7f))
        title.text = name
        title.setTextColor(fg)
        buttons.visibility = if (m.showActions) View.VISIBLE else View.GONE
        if (m.showActions) {
            accept.text = context.getString(m.acceptLabel!!)
            accept.setTextColor(p.onAccent)
            accept.background = rippleBg(roundRect(p.accent, 18f.dp), 18f.dp, withAlpha(p.onAccent, 0.2f))
            decline.text = context.getString(ru.spiritus.android.R.string.invite_action_decline)
            decline.setTextColor(p.link)
            decline.background = rippleBg(roundRect(p.soft, 18f.dp), 18f.dp, p.ripple)
        }
        status.visibility = if (m.statusLabel != null) View.VISIBLE else View.GONE
        m.statusLabel?.let { status.text = context.getString(it) }
        status.setTextColor(withAlpha(fg, 0.7f))
        contentDescription = "${typeLabel.text}, $name" + (m.statusLabel?.let { ", " + context.getString(it) } ?: "")
        visibility = View.VISIBLE
    }
}
