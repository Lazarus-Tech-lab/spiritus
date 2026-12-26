package ru.spiritus.android.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import java.util.UUID

/** #597: канал `app_update` и уведомления скачивания обновления (без звука). */
object AppUpdateNotifier {
    const val CHANNEL_ID = "app_update"
    const val ID_PROGRESS = 5970
    const val ID_READY = 5971

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    private fun openApp(context: Context, install: Boolean): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.EXTRA_INSTALL_UPDATE, install)
        return PendingIntent.getActivity(
            context, if (install) 5971 else 5970, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Foreground-уведомление воркера: прогресс [percent] (null — неопределённый) и «Отмена». */
    fun foreground(context: Context, workId: UUID, versionName: String, percent: Int?): ForegroundInfo {
        ensureChannel(context)
        val cancel = WorkManager.getInstance(context).createCancelPendingIntent(workId)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(context.getString(R.string.update_notif_downloading, versionName))
            .setContentText(percent?.let { "$it%" })
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(context, false))
            .addAction(0, context.getString(R.string.common_cancel), cancel)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(ID_PROGRESS, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(ID_PROGRESS, n)
    }

    /** «Обновление готово — установить»; тап открывает приложение и запускает установку. */
    fun ready(context: Context, versionName: String) {
        ensureChannel(context)
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(context.getString(R.string.update_notif_ready, versionName))
            .setContentText(context.getString(R.string.update_notif_ready_hint))
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(context, true))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_READY, n) }
    }

    fun cancelReady(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID_READY) }
    }
}
