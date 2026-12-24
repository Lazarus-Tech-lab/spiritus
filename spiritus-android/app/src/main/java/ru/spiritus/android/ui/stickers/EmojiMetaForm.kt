package ru.spiritus.android.ui.stickers

import android.content.Context
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import ru.spiritus.android.R
import ru.spiritus.android.ui.EmojiMetaError
import ru.spiritus.android.ui.addEmojiItem
import ru.spiritus.android.ui.addKeywordItem
import ru.spiritus.android.ui.chat.FlowLayout
import ru.spiritus.android.ui.emojiMetaError
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.OverlayHost
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.choose
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.rippleBg
import ru.spiritus.android.ui.kit.roundRect
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.textView
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.moveItem

/**
 * Поля метаданных смайлика (#481): имя, эмодзи (несколько, первый основной, порядок меняется),
 * ключевые слова (чипсы). Используется в редакторе смайлика и в листе правки (PATCH).
 */
class EmojiMetaForm(
    private val context: Context,
    private val overlays: OverlayHost,
    name: String = "",
    var emojis: List<String> = emptyList(),
    var keywords: List<String> = emptyList(),
) {
    private val nameField: EditText = textField(context, context.getString(R.string.emoji_meta_name)).apply {
        setText(name); filters = arrayOf(InputFilter.LengthFilter(32)); setSingleLine()
    }
    private val nameError = context.textView(null, Type.Caption).apply { visibility = View.GONE }
    private val emojiBox = FlowLayout(context, 6.dp)
    private val emojiInput = textField(context, context.getString(R.string.emoji_meta_emoji_hint)).apply {
        filters = arrayOf(InputFilter.LengthFilter(32)); setSingleLine()
    }
    private val emojiError = context.textView(null, Type.Caption).apply { visibility = View.GONE }
    private val kwBox = FlowLayout(context, 6.dp)
    private val kwInput = textField(context, context.getString(R.string.emoji_meta_kw_hint)).apply {
        filters = arrayOf(InputFilter.LengthFilter(32)); setSingleLine()
    }

    val name: String get() = nameField.text.toString().trim()

    val view: LinearLayout = context.vbox {
        text(context.getString(R.string.emoji_meta_name), Type.CaptionBold, MATCH) { margins(top = 8.dp) }
        addView(nameField, LinearLayout.LayoutParams(MATCH, 48.dp).apply { topMargin = 4.dp })
        addView(nameError, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 4.dp })
        text(context.getString(R.string.emoji_meta_emojis), Type.CaptionBold, MATCH) { margins(top = 12.dp) }
        addView(emojiBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
        addView(inputRow(emojiInput) { emojis = addEmojiItem(emojis, it); renderChips() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
        addView(emojiError, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 4.dp })
        text(context.getString(R.string.emoji_meta_kw), Type.CaptionBold, MATCH) { margins(top = 12.dp) }
        addView(kwBox, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
        addView(inputRow(kwInput) { keywords = addKeywordItem(keywords, it); renderChips() }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = 6.dp })
    }

    init { renderChips() }

    private fun inputRow(field: EditText, onAdd: (String) -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(field, LinearLayout.LayoutParams(0, 48.dp, 1f))
        val add = button(context.getString(R.string.emoji_meta_add), filled = false) {
            val raw = field.text.toString()
            field.setText("")
            onAdd(raw)
        }
        add.layoutParams = LinearLayout.LayoutParams(WRAP, 44.dp).apply { marginStart = 8.dp }
    }

    private fun chip(label: String, onClick: () -> Unit): TextView = context.textView(label, Type.Tab).apply {
        val p = Theme.palette
        gravity = Gravity.CENTER; setPadding(14.dp, 0, 14.dp, 0)
        setTextColor(p.text)
        background = rippleBg(roundRect(p.soft, 18f.dp), 18f.dp)
        setOnClickListener { onClick() }
        minimumHeight = 36.dp
    }

    private fun renderChips() {
        emojiBox.removeAllViews()
        emojis.forEachIndexed { i, e ->
            val c = chip(if (i == 0) "$e ★" else e) { emojiMenu(i) }
            emojiBox.addView(c, LinearLayout.LayoutParams(WRAP, 36.dp))
        }
        kwBox.removeAllViews()
        keywords.forEachIndexed { i, k ->
            kwBox.addView(chip("$k ×") { keywords = keywords.filterIndexed { j, _ -> j != i }; renderChips() }, LinearLayout.LayoutParams(WRAP, 36.dp))
        }
        if (emojis.isNotEmpty()) emojiError.visibility = View.GONE
        Theme.apply(emojiBox); Theme.apply(kwBox)
    }

    private fun emojiMenu(i: Int) {
        val actions = buildList<Pair<String, () -> Unit>> {
            if (i > 0) add(context.getString(R.string.emoji_meta_first) to { emojis = moveItem(emojis, i, -i) })
            if (i > 0) add(context.getString(R.string.emoji_meta_left) to { emojis = moveItem(emojis, i, -1) })
            if (i < emojis.size - 1) add(context.getString(R.string.emoji_meta_right) to { emojis = moveItem(emojis, i, 1) })
            add(context.getString(R.string.emoji_meta_remove) to { emojis = emojis.filterIndexed { j, _ -> j != i } })
        }
        overlays.choose(context, emojis[i], actions.map { it.first }, -1) { actions[it].second(); renderChips() }
    }

    /** Показывает ошибку у поля имени (в т.ч. «name already used» от сервера); null — скрыть. */
    fun setNameError(text: String?) {
        nameError.text = text
        nameError.setTextColor(Theme.palette.danger)
        nameError.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    /** Локальная проверка; ошибка показывается у поля. true — можно отправлять. */
    fun validate(): Boolean {
        val err = emojiMetaError(name, emojis)
        setNameError(if (err == EmojiMetaError.NAME) context.getString(R.string.emoji_meta_name_err) else null)
        emojiError.text = context.getString(R.string.emoji_meta_emoji_err)
        emojiError.setTextColor(Theme.palette.danger)
        emojiError.visibility = if (err == EmojiMetaError.EMOJI) View.VISIBLE else View.GONE
        return err == null
    }

    fun applyEnabled(enabled: Boolean) { nameField.isEnabled = enabled }
}
