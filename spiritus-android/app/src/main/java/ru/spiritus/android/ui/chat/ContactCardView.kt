package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import ru.spiritus.android.R
import ru.spiritus.android.data.ContactInfo
import ru.spiritus.android.ui.ContactCardModel
import ru.spiritus.android.ui.contactCardModel
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.withAlpha
import ru.spiritus.android.ui.widgets.AvatarView

/** #586: карточка контакта в пузыре: аватар (тап — профиль), имя, @ник, «Написать» и «Добавить в контакты». */
class ContactCardView(context: Context) : LinearLayout(context) {
    private val avatar = AvatarView(context, 44.dp)
    val name: TextView = context.textView(null, Type.Body).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
    val username: TextView = context.textView(null, Type.Caption)
    private val buttons = LinearLayout(context).apply { orientation = HORIZONTAL }
    val write: TextView = context.textView(null, Type.Tab).apply { gravity = Gravity.CENTER; minHeight = 36.dp }
    val add: TextView = context.textView(null, Type.Tab).apply { gravity = Gravity.CENTER; minHeight = 36.dp }

    var onWrite: ((ContactInfo) -> Unit)? = null
    /** Второй аргумент — «запрос завершён»: снимает блокировку кнопки. */
    var onAdd: ((ContactInfo, () -> Unit) -> Unit)? = null
    var onAvatar: ((ContactInfo) -> Unit)? = null
    private var info: ContactInfo? = null
    var model: ContactCardModel? = null
        private set

    init {
        orientation = VERTICAL
        setPadding(2.dp, 4.dp, 2.dp, 4.dp)
        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(avatar, LayoutParams(44.dp, 44.dp).apply { marginEnd = 10.dp })
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        col.addView(name, LayoutParams(WRAP, WRAP))
        col.addView(username, LayoutParams(WRAP, WRAP))
        head.addView(col, LayoutParams(0, WRAP, 1f))
        addView(head, LayoutParams(LayoutParams.MATCH_PARENT, WRAP))
        buttons.addView(write, LayoutParams(0, WRAP, 1f).apply { marginEnd = 6.dp })
        buttons.addView(add, LayoutParams(0, WRAP, 1f))
        addView(buttons, LayoutParams(LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = 8.dp })
        write.isClickable = true
        add.isClickable = true
        avatar.isClickable = true
        avatar.setOnClickListener { info?.let { onAvatar?.invoke(it) } }
        write.setOnClickListener { info?.let { onWrite?.invoke(it) } }
        add.setOnClickListener { if (add.isEnabled) info?.let { i -> busy(true); onAdd?.invoke(i) { if (info == i) busy(false) } } }
    }

    fun busy(on: Boolean) { add.isEnabled = !on; add.alpha = if (on) 0.5f else 1f }

    fun bind(info: ContactInfo, selfId: String?, fg: Int, avatarUrl: String?, scope: CoroutineScope) {
        val p = Theme.palette
        if (this.info != info) busy(false)
        this.info = info
        val m = contactCardModel(info, selfId)
        model = m
        avatar.set(info.displayName, info.userId, avatarUrl, scope)
        name.text = info.displayName
        name.setTextColor(fg)
        username.text = m.username
        username.setTextColor(withAlpha(fg, 0.7f))
        buttons.visibility = if (m.showWrite) View.VISIBLE else View.GONE
        write.text = context.getString(R.string.contact_card_write)
        write.setTextColor(p.onAccent)
        write.background = rippleBg(roundRect(p.accent, 18f.dp), 18f.dp, withAlpha(p.onAccent, 0.2f))
        add.visibility = if (m.showAdd) View.VISIBLE else View.GONE
        add.text = context.getString(R.string.contact_card_add)
        add.setTextColor(p.link)
        add.background = rippleBg(roundRect(p.soft, 18f.dp), 18f.dp, p.ripple)
        contentDescription = info.displayName + ", " + m.username
        visibility = View.VISIBLE
    }
}
