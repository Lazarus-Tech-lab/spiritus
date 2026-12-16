package ru.spiritus.android.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import ru.spiritus.android.R

/** #49: все уведомления о сообщениях в одной группе + сводное «N чатов» с раскрытием по чатам. */
object MessageNotificationGroup {
    const val GROUP_KEY = "spiritus_messages"
    const val SUMMARY_ID = 1002 // 1001 занят служебным уведомлением сервиса

    /** Строки сводного: без пустых и дублей, не больше [max] (чистая функция, для теста). */
    fun summaryLines(titles: List<String>, max: Int = 5): List<String> =
        titles.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max)

    /** Перестроить сводное по активным уведомлениям группы; если дочерних нет — снять сводное. */
    fun refreshSummary(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val children = manager.activeNotifications.filter {
            it.notification.group == GROUP_KEY && it.id != SUMMARY_ID
        }
        if (children.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(SUMMARY_ID)
            return
        }
        val title = context.getString(R.string.notif_group_title, children.size)
        val titles = children.mapNotNull {
            it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
                ?.takeIf { t -> t.isNotEmpty() }
        }
        val inbox = NotificationCompat.InboxStyle()
        summaryLines(titles).forEach { inbox.addLine(it) }
        val summary = NotificationCompat.Builder(context, SseDaemonService.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            // Звук/вибрация только у дочерних уведомлений.
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .setContentTitle(title)
            .setStyle(inbox.setSummaryText(title))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(SUMMARY_ID, summary)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS не выдан — уведомление молча пропускается системой.
        }
    }
}