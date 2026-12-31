package ru.spiritus.android.ui.chat

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.widgets.AvatarView

/** #692: payload из deep-link `?start=` по id чата; живёт до отправки `/start`. */
object BotStart {
    private val payloads = HashMap<String, String>()
    fun setPayload(chatId: String, payload: String?) { if (payload.isNullOrEmpty()) payloads.remove(chatId) else payloads[chatId] = payload }
    fun payload(chatId: String): String? = payloads[chatId]
    fun consume(chatId: String): String? = payloads.remove(chatId)

    /** Текст, который шлёт «Начать»: `/start` или `/start <payload>`. */
    fun startText(payload: String?): String = if (payload.isNullOrEmpty()) "/start" else "/start $payload"
}

/**
 * #692: карточка пустого личного чата с ботом: аватар, имя, @username и кнопка «Начать».
 * #710: описание бота (botDescription) показывается под @username, если оно есть.
 */
class BotStartCard(context: Context) : LinearLayout(context) {
    private val avatar = AvatarView(context, 72.dp)
    val nameView: TextView = context.textView(null, Type.Toolbar)
    val userView: TextView = context.textView(null, Type.Subtitle)
    private val descView: TextView = context.textView(null, Type.Preview)
    private val hint: TextView = context.textView(context.getString(R.string.bot_start_hint), Type.Preview)
    val startButton: TextView = context.textView(context.getString(R.string.bot_start), Type.Tab)
    var onStart: (() -> Unit)? = null

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(24.dp, 24.dp, 24.dp, 24.dp)
        addView(avatar, LayoutParams(72.dp, 72.dp))
        addView(nameView, LayoutParams(WRAP, WRAP).apply { topMargin = 12.dp })
        addView(userView, LayoutParams(WRAP, WRAP))
        descView.gravity = Gravity.CENTER
        descView.maxLines = 6
        descView.ellipsize = android.text.TextUtils.TruncateAt.END
        descView.visibility = GONE
        addView(descView, LayoutParams(WRAP, WRAP).apply { topMargin = 8.dp })
        hint.gravity = Gravity.CENTER
        addView(hint, LayoutParams(WRAP, WRAP).apply { topMargin = 8.dp })
        startButton.gravity = Gravity.CENTER
        startButton.minWidth = 160.dp
        startButton.minHeight = 44.dp
        startButton.isClickable = true
        startButton.setOnClickListener { if (startButton.isEnabled) onStart?.invoke() }
        addView(startButton, LayoutParams(WRAP, WRAP).apply { topMargin = 16.dp })
    }

    fun bind(name: String, username: String?, id: String, avatarUrl: String?, scope: kotlinx.coroutines.CoroutineScope, description: String? = null) {
        val p = Theme.palette
        avatar.set(name, id, avatarUrl, scope)
        nameView.text = name
        nameView.setTextColor(p.text)
        userView.text = username?.let { "@$it" }.orEmpty()
        userView.setTextColor(p.muted)
        descView.text = description.orEmpty()
        descView.visibility = if (description.isNullOrBlank()) GONE else VISIBLE
        descView.setTextColor(p.text)
        hint.setTextColor(p.muted)
        startButton.setTextColor(p.onAccent)
        startButton.background = rippleBg(roundRect(p.accent, 22f.dp), 22f.dp, p.ripple)
    }

    fun setBusy(on: Boolean) { startButton.isEnabled = !on; startButton.alpha = if (on) 0.5f else 1f }
}
