package ru.spiritus.android.ui.chat

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import ru.spiritus.android.R
import ru.spiritus.android.core.SecretSession
import ru.spiritus.android.ui.AppScreen
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.bg
import ru.spiritus.android.ui.kit.button
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.text
import ru.spiritus.android.ui.kit.vbox
import ru.spiritus.android.ui.widgets.topBar

/**
 * #29: проверка ключа секретного чата. Сетка эмодзи (4×3) и hex одинаковы у обоих
 * собеседников; «Ключ проверен» хранится локально. При смене ключа собеседника — предупреждение.
 */
class SecretKeyVerifyScreen(private val chatId: String) : AppScreen() {
    override val dest: Dest get() = Dest.SecretKeyVerify(chatId)

    private lateinit var col: LinearLayout

    // #492: E2EE-ключи активного аккаунта (сервер+аккаунт).
    private fun session(): SecretSession? = vm.secretSession()

    override fun build(): View = context.vbox {
        bg { it.surf }
        topBar(string(R.string.secret_verify_title), onBack = { close() })
        val scroll = ScrollView(context)
        addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        col = context.vbox { pad(16.dp, 16.dp, 16.dp, 24.dp); insetsPadding(bottom = true) }
        scroll.addView(col)
        render()
    }

    private fun render() {
        col.removeAllViews()
        val session = session()
        val fp = session?.fingerprint(chatId)
        if (session == null || fp == null) {
            col.text(string(R.string.secret_verify_waiting), Type.Subtitle, MATCH) { color { it.muted } }
            return
        }
        if (session.keyChanged(chatId)) {
            col.text(string(R.string.secret_verify_changed_notice), Type.Subtitle, MATCH) {
                color { it.danger }; pad(0, 0, 0, 16.dp)
            }
        }
        // Сетка 4×3.
        for (row in fp.emoji.chunked(4)) {
            val line = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (e in row) {
                val cell = line.text(e, Type.Toolbar, 0) { textSize = 36f; gravity = Gravity.CENTER; pad(0, 8.dp, 0, 8.dp) }
                cell.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(line, LinearLayout.LayoutParams(MATCH, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        col.text(fp.hex, Type.Subtitle, MATCH) { gravity = Gravity.CENTER; color { it.muted }; pad(0, 16.dp, 0, 16.dp) }
        col.text(string(R.string.secret_verify_hint), Type.Subtitle, MATCH) { color { it.muted } }
        val verified = session.isVerified(chatId)
        col.text(string(if (verified) R.string.secret_verify_status_ok else R.string.secret_verify_status_no), Type.Section, MATCH) {
            pad(0, 16.dp, 0, 8.dp)
        }
        col.button(string(if (verified) R.string.secret_verify_unmark else R.string.secret_verify_mark)) {
            session.setVerified(chatId, !verified)
            render()
        }
    }
}
