package ru.spiritus.android.ui.call

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.call.CallManager
import ru.spiritus.android.call.CallUiState
import ru.spiritus.android.ui.kit.Type
import ru.spiritus.android.ui.kit.WRAP
import ru.spiritus.android.ui.kit.MATCH
import ru.spiritus.android.ui.kit.add
import ru.spiritus.android.ui.kit.clickable
import ru.spiritus.android.ui.kit.color
import ru.spiritus.android.ui.kit.dp
import ru.spiritus.android.ui.kit.icon
import ru.spiritus.android.ui.kit.insetsPadding
import ru.spiritus.android.ui.kit.margins
import ru.spiritus.android.ui.kit.pad
import ru.spiritus.android.ui.kit.singleLine
import ru.spiritus.android.ui.kit.text

/**
 * #467: полоска «Вернуться к звонку» над содержимым приложения — видна, пока звонок живой, а экран
 * звонка закрыт. Нажатие вызывает [onOpen] (App открывает `Dest.Call`).
 */
class CallReturnBar(context: Context, private val calls: CallManager, scope: CoroutineScope, private val onOpen: () -> Unit) {
    private val label: TextView
    private var last = CallUiState()

    val view: View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        pad(16.dp, 8.dp)
        visibility = View.GONE
        insetsPadding(top = false)
        clickable(0f, { it.accent }) { onOpen() }
    }.also { bar ->
        (bar as LinearLayout).icon(R.drawable.ic_call, 20.dp, { it.onAccent })
        label = bar.text("", Type.Strong) { color { it.onAccent }; singleLine(); margins(start = 10.dp) }
    }

    init {
        scope.launch {
            combine(calls.ui, calls.screenOpenFlow) { st, open -> st to open }.collect { (st, open) ->
                last = st
                render(open)
            }
        }
        scope.launch {
            while (true) { delay(1000); if (view.visibility == View.VISIBLE) render(calls.screenOpen) }
        }
    }

    private fun render(screenOpen: Boolean) {
        val show = last.isLive && !screenOpen
        view.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            val ctx = view.context
            label.text = ctx.getString(R.string.call_bar_with, last.peerName.ifBlank { ctx.getString(R.string.call_title_fallback) }, callStatusText(ctx, last))
        }
    }
}
