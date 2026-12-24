package ru.spiritus.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.call.CallUiState
import ru.spiritus.android.core.AppLog
import ru.spiritus.android.core.call.CallPhase

/**
 * #467: держит процесс и микрофон живыми, пока идёт звонок (тип `phoneCall|microphone`).
 * В уведомлении — собеседник и «Завершить»; нажатие возвращает на экран звонка.
 */
class CallForegroundService : Service() {
    private var scope: CoroutineScope? = null
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val calls = (application as SpiritusApp).container.calls
        if (intent?.action == ACTION_HANGUP) {
            calls.hangup()
            return START_NOT_STICKY
        }
        ensureChannel()
        val first = notification(calls.ui.value)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
                if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(NOTIFICATION_ID, first, type)
            } else {
                startForeground(NOTIFICATION_ID, first)
            }
        } catch (e: Exception) {
            AppLog.i("call", "startForeground: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        if (watcher == null) {
            val sc = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            scope = sc
            watcher = sc.launch {
                val sse = (application as SpiritusApp).container.inAppSse
                calls.ui.collect { st ->
                    if (!st.isLive) {
                        sse.release(ru.spiritus.android.data.InAppSse.Holder.CALL)
                        stopSelf()
                    } else {
                        sse.acquire(ru.spiritus.android.data.InAppSse.Holder.CALL) // #533: SSE звонка не зависит от Activity
                        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(st))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        (application as SpiritusApp).container.inAppSse.release(ru.spiritus.android.data.InAppSse.Holder.CALL)
        scope?.cancel()
        scope = null
        watcher = null
        super.onDestroy()
    }

    private fun notification(st: CallUiState): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_CALL, true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val hang = PendingIntent.getService(
            this, 1,
            Intent(this, CallForegroundService::class.java).setAction(ACTION_HANGUP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val status = when (st.phase) {
            CallPhase.OUTGOING -> R.string.call_status_calling
            CallPhase.INCOMING -> R.string.call_status_incoming
            CallPhase.CONNECTING -> R.string.call_status_connecting
            CallPhase.RECONNECTING -> R.string.call_status_reconnecting
            else -> R.string.call_status_ongoing
        }
        return NotificationCompat.Builder(this, CHANNEL_CALL)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(st.peerName.ifBlank { getString(R.string.call_title_fallback) })
            .setContentText(getString(status))
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.call_hangup), hang)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CALL, getString(R.string.call_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
    }

    companion object {
        const val CHANNEL_CALL = "calls"
        const val NOTIFICATION_ID = 7467
        const val ACTION_HANGUP = "ru.spiritus.android.CALL_HANGUP"

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, CallForegroundService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, CallForegroundService::class.java))
        }
    }
}
