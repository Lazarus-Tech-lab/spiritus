package ru.spiritus.android.ui.chat

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.widget.LinearLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import ru.spiritus.android.R
import ru.spiritus.android.data.ApiClient
import ru.spiritus.android.data.ScheduledMessageResponse
import ru.spiritus.android.ui.apiErrorText
import ru.spiritus.android.ui.kit.*
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * #28: отложенные сообщения чата — выбор времени, строка-индикатор над полем ввода,
 * список с правкой текста/времени и отменой. Только текст; в SECRET-чатах не используется.
 */
class ScheduledMessages(
    private val context: Context,
    private val scope: CoroutineScope,
    private val overlays: OverlayHost,
    private val api: () -> ApiClient,
    private val chatId: String,
    private val toast: (String) -> Unit,
) {
    private var items: List<ScheduledMessageResponse> = emptyList()
    private lateinit var bar: LinearLayout
    private lateinit var barText: android.widget.TextView

    fun buildBar(column: LinearLayout) {
        bar = column.hbox {
            minimumHeight = 40.dp
            pad(16.dp, 0, 16.dp, 0)
            bg { it.bg }
            visibility = android.view.View.GONE
            barText = text(null, Type.Preview) { weight = 1f; color { it.link } }
            clickable { showList() }
        }
    }

    private fun render() {
        bar.visibility = if (items.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        barText.text = context.getString(R.string.sched_bar, items.size)
    }

    fun refresh() {
        scope.launch { runCatching { api().scheduledMessages(chatId) }.onSuccess { items = it; render() } }
    }

    private fun fmt(iso: String): String = runCatching {
        ZonedDateTime.ofInstant(Instant.parse(iso), ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
    }.getOrDefault(iso)

    /** Дата, затем время; в прошлом — тост и повтор невозможен (пользователь вызывает заново). */
    private fun pickTime(initial: Instant?, onPicked: (Instant) -> Unit) {
        val base = ZonedDateTime.ofInstant(initial ?: Instant.now().plusSeconds(3600), ZoneId.systemDefault())
        val dp = DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                val at = LocalDateTime.of(y, m + 1, d, h, min).atZone(ZoneId.systemDefault()).toInstant()
                if (at.isAfter(Instant.now().plusSeconds(10))) onPicked(at) else toast(context.getString(R.string.sched_pick_future))
            }, base.hour, base.minute, true).show()
        }, base.year, base.monthValue - 1, base.dayOfMonth)
        dp.datePicker.minDate = System.currentTimeMillis() - 1000
        dp.show()
    }

    /** Долгое нажатие «Отправить»: выбрать время и запланировать текущий текст. [onScheduled] — очистить поле/ответ. */
    fun scheduleNew(body: String, replyToId: String?, topicId: String?, onScheduled: () -> Unit) {
        if (body.isBlank()) return
        pickTime(null) { at ->
            scope.launch {
                runCatching { api().scheduleMessage(chatId, body, at.toString(), replyToId, topicId) }
                    .onSuccess { items = (items + it).sortedBy { s -> s.sendAt }; render(); onScheduled(); toast(context.getString(R.string.sched_scheduled_toast)) }
                    .onFailure { toast(apiErrorText(context, it)) }
            }
        }
    }

    private fun showList() {
        if (items.isEmpty()) return
        val rows = items.map { s ->
            MenuItem("${fmt(s.sendAt)}\n${s.body.orEmpty().take(80)}", R.drawable.ic_send) { showActions(s) }
        }
        overlays.show(Sheet(context, context.getString(R.string.sched_title), rows))
    }

    private fun showActions(s: ScheduledMessageResponse) {
        overlays.show(Sheet(context, fmt(s.sendAt), listOf(
            MenuItem(context.getString(R.string.sched_edit_text), R.drawable.ic_edit) {
                overlays.prompt(context, context.getString(R.string.sched_edit_text), s.body.orEmpty(),
                    context.getString(R.string.sched_edit_hint), context.getString(R.string.common_save)) { t ->
                    if (t.isBlank()) return@prompt false
                    patch(s, t.trim(), null); true
                }
            },
            MenuItem(context.getString(R.string.sched_edit_time), R.drawable.ic_clock) {
                pickTime(runCatching { Instant.parse(s.sendAt) }.getOrNull()) { at -> patch(s, null, at.toString()) }
            },
            MenuItem(context.getString(R.string.sched_cancel), R.drawable.ic_trash, danger = true) { cancel(s) },
        )))
    }

    private fun patch(s: ScheduledMessageResponse, body: String?, sendAt: String?) {
        scope.launch {
            runCatching { api().updateScheduledMessage(chatId, s.id, body, sendAt) }
                .onSuccess { u -> items = items.map { if (it.id == u.id) u else it }.sortedBy { it.sendAt }; render() }
                .onFailure { toast(apiErrorText(context, it)); refresh() }
        }
    }

    private fun cancel(s: ScheduledMessageResponse) {
        scope.launch {
            runCatching { api().cancelScheduledMessage(chatId, s.id) }
                .onSuccess { items = items.filterNot { it.id == s.id }; render() }
                .onFailure { toast(apiErrorText(context, it)); refresh() }
        }
    }
}
