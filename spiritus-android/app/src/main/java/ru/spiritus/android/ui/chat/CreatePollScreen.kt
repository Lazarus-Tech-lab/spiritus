package ru.spiritus.android.ui.chat

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.R
import ru.spiritus.android.data.CreatePollRequest
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Theme
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.textField
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.settingsGroup
import ru.spiritus.android.ui.widgets.switchRow
import ru.spiritus.android.ui.widgets.topBar

/**
 * #327: новый опрос или список задач. Вопрос, варианты (пустое поле в конце добавляет следующий, до 12),
 * «Несколько ответов», «Анонимный» (только опрос), «Список задач» — пункты отмечают участники.
 */
class CreatePollScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.CreatePoll(chatId)

    private lateinit var question: EditText
    private lateinit var options: LinearLayout
    private lateinit var pollSwitches: LinearLayout
    private var checklist = false
    private var multiple = false
    private var anonymous = true
    private var busy = false

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.poll_new), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val col = context.vbox { pad(12.dp, 8.dp, 12.dp, 24.dp); insetsPadding(bottom = true) }
        scroll.addView(col)
        col.settingsGroup(string(R.string.poll_question)) {
            question = textField(context, string(R.string.poll_question_hint)).also { addView(it, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(16.dp, 4.dp, 16.dp, 10.dp) }) }
        }
        options = col.settingsGroup(string(R.string.poll_options)) {}
        (options.layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12.dp
        repeat(2) { addOption() }
        val settings = col.settingsGroup(null) {
            switchRow(string(R.string.poll_checklist_mode), string(R.string.poll_checklist_hint), checklist) { checklist = it; pollSwitches.visibility = if (it) View.GONE else View.VISIBLE }
        }
        (settings.layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12.dp
        pollSwitches = col.settingsGroup(null) {
            switchRow(string(R.string.poll_anonymous_switch), null, anonymous) { anonymous = it }
            switchRow(string(R.string.poll_multiple_switch), null, multiple) { multiple = it }
        }
        (pollSwitches.layoutParams as? LinearLayout.LayoutParams)?.topMargin = 12.dp
        val actions = context.vbox { pad(4.dp, 16.dp, 4.dp, 0) }
        col.addView(actions)
        actions.button(string(R.string.poll_create)) { submit() }
        col.text(string(R.string.poll_limits), Type.Subtitle, MATCH) { color { it.muted }; pad(8.dp, 8.dp, 8.dp, 0) }
    }

    /** Новое поле варианта; ввод в последнее поле добавляет следующее (до 12). */
    private fun addOption() {
        if (optionFields().size >= 12) return
        val field = textField(context, string(R.string.poll_option_hint, optionFields().size + 1))
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!s.isNullOrBlank() && optionFields().lastOrNull() === field) addOption()
            }
        })
        options.addView(field, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(16.dp, 4.dp, 16.dp, 6.dp) })
        Theme.apply(field)
    }

    private fun optionFields(): List<EditText> = (0 until options.childCount).map { options.getChildAt(it) }.filterIsInstance<EditText>()

    private fun submit() {
        if (busy) return
        val q = question.text.toString().trim()
        val opts = optionFields().map { it.text.toString().trim() }.filter { it.isNotEmpty() }
        if (q.isEmpty()) { app.toast(string(R.string.poll_need_question)); return }
        if (opts.size < (if (checklist) 1 else 2)) { app.toast(string(if (checklist) R.string.poll_need_item else R.string.poll_need_options)); return }
        busy = true
        launch {
            runCatching {
                vm.api.createPoll(chatId, CreatePollRequest(if (checklist) "CHECKLIST" else "POLL", q, opts, multiple && !checklist, anonymous && !checklist,
                    java.util.UUID.randomUUID().toString()))
            }.onSuccess { close() }.onFailure { app.toast(apiErrorText(context, it)) }
            busy = false
        }
    }
}
