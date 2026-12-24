package ru.spiritus.android.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.SettingsStore
import ru.spiritus.android.core.call.CallNotifyLogic
import ru.spiritus.android.core.call.CallPhase
import ru.spiritus.android.data.SseHub
import ru.spiritus.android.service.CallActionReceiver
import ru.spiritus.android.service.SseDaemonService

/**
 * #468: подписан на [CallManager.ui]. В фазе INCOMING звонит ([CallRinger]) и держит уведомление
 * `CallStyle.forIncomingCall` с fullScreenIntent (на блокировке — полный экран, иначе heads-up);
 * при выходе из фазы гасит звук и уведомление, а по MISSED ставит «Пропущенный звонок».
 * Foreground-сервис не поднимаем: процесс держит SseDaemonService, а запуск FGS из фона запрещён.
 */
class IncomingCallNotifier(
    context: Context,
    private val calls: CallManager,
    private val settings: SettingsStore,
    scope: CoroutineScope,
) {
    private val ctx = context.applicationContext
    private val ringer = CallRinger(ctx)

    init {
        scope.launch {
            var prev = CallPhase.IDLE
            combine(calls.ui, SseHub.appForegroundFlow) { st, fg -> st to fg }.collect { (st, fg) ->
                runCatching {
                    if (CallNotifyLogic.showIncoming(st.phase)) {
                        if (prev != CallPhase.INCOMING) {
                            ringer.start(settings.callRingtone.first(), settings.callVibrate.first())
                        }
                        // Приложение открыто — экран звонка уже показан внутри него; ушло в фон при INCOMING — показываем.
                        if (CallNotifyLogic.shouldShowIncomingNotification(st.phase, fg)) showIncoming(st)
                        else NotificationManagerCompat.from(ctx).cancel(INCOMING_ID)
                    } else if (prev == CallPhase.INCOMING) {
                        ringer.stop()
                        NotificationManagerCompat.from(ctx).cancel(INCOMING_ID)
                    }
                    if (CallNotifyLogic.shouldNotifyMissed(prev, st.phase, st.isCaller, st.endReason)) showMissed(st)
                }.onFailure { AppLog.i("call", "notifier: ${it.message}") }
                prev = st.phase
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_INCOMING, ctx.getString(R.string.call_incoming_channel_name), NotificationManager.IMPORTANCE_HIGH).apply {
                // Звук и вибрацию ведёт CallRinger (по настройкам звонков), канал молчит.
                setSound(null, null as AudioAttributes?)
                enableVibration(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            },
        )
    }

    private fun openCall(extra: String?, code: Int, callId: String? = null): PendingIntent = PendingIntent.getActivity(
        ctx, code,
        Intent(ctx, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_OPEN_CALL, true)
            if (extra != null) putExtra(extra, true)
            if (callId != null) putExtra(MainActivity.EXTRA_CALL_ID, callId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showIncoming(st: CallUiState) {
        ensureChannel()
        val name = st.peerName.ifBlank { ctx.getString(R.string.call_title_fallback) }
        val decline = PendingIntent.getBroadcast(
            ctx, 3,
            Intent(ctx, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_DECLINE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = openCall(null, 1)
        val n = NotificationCompat.Builder(ctx, CHANNEL_INCOMING)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(name)
            .setContentText(ctx.getString(R.string.call_status_incoming))
            .setStyle(
                NotificationCompat.CallStyle.forIncomingCall(
                    Person.Builder().setName(name).setImportant(true).build(),
                    decline,
                    openCall(MainActivity.EXTRA_CALL_ANSWER, 2, st.callId),
                ),
            )
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(body)
            .setFullScreenIntent(body, true)
            .setTimeoutAfter(65_000)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(INCOMING_ID, n)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS не выдан: рингтон всё равно звучит, экран откроется при входе в приложение.
        }
    }

    private fun showMissed(st: CallUiState) {
        val chatId = st.chatId
        val name = st.peerName.ifBlank { ctx.getString(R.string.call_title_fallback) }
        val open = if (chatId != null) MainActivity.openChatIntent(ctx, chatId) else Intent(ctx, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            ctx, (chatId ?: "missed").hashCode(), open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, SseDaemonService.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(ctx.getString(R.string.call_missed_notif, name))
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify("missed_call", (st.callId ?: name).hashCode(), n)
        } catch (_: SecurityException) {
        }
    }

    companion object {
        const val CHANNEL_INCOMING = "calls_incoming"
        const val INCOMING_ID = 7468
    }
}
