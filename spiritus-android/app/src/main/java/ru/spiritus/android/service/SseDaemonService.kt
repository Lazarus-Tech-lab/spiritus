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
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.spiritus.android.MainActivity
import ru.spiritus.android.R
import ru.spiritus.android.SpiritusApp
import ru.spiritus.android.core.TextStyles
import ru.spiritus.android.data.NotificationPayload
import ru.spiritus.android.data.SseClient
import ru.spiritus.android.data.SseConnectionState
import ru.spiritus.android.data.SseHub

/**
 * Background SSE daemon (no Firebase/FCM): a foreground service that keeps
 * the `GET /api/events/stream` connection alive while the app is closed.
 * Server heartbeats (~30 s) double as presence keep-alive; incoming
 * `notification.created` events become system notifications (unless the
 * same chat is already open in the foreground UI).
 */
class SseDaemonService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var streamJob: Job? = null
    private var stateJob: Job? = null

    // Notifications already shown in this service lifetime (ids), capped.
    private val shownIds = mutableSetOf<String>()
    // SSE (re)connect moment: the server replays unread backlog right after
    // connecting; those events predate it and must not re-notify (the user
    // already saw them / will see unread counters in the app).
    @Volatile private var streamStartedAtMs: Long = 0L

    private fun markShown(id: String) {
        synchronized(shownIds) {
            shownIds += id
            while (shownIds.size > 200) {
                val eldest = shownIds.iterator().next()
                shownIds.remove(eldest)
            }
        }
    }

    private fun wasShown(id: String?): Boolean {
        if (id == null) return false
        return synchronized(shownIds) { id in shownIds }
    }

    private val app: SpiritusApp get() = application as SpiritusApp
    private val api get() = app.container.api

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForegroundCompat(statusNotification(SseConnectionState.CONNECTING))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        streamStartedAtMs = System.currentTimeMillis()
        val server = app.container.api.server
        if (server == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        streamJob?.cancel()
        stateJob?.cancel()

        stateJob = scope.launch {
            SseHub.connectionState.collectLatest { state ->
                try {
                    NotificationManagerCompat.from(this@SseDaemonService)
                        .notify(SERVICE_NOTIF_ID, statusNotification(state))
                } catch (e: SecurityException) {
                    // POST_NOTIFICATIONS not granted (Android 13+): the system
                    // simply hides the notification; the service keeps running.
                }
            }
        }

        val sse = SseClient(
            api = api,
            accessTokenProvider = { api.currentAccessToken() },
            onUnauthorized = { api.refreshSession() }
        )
        streamJob = scope.launch {
            sse.stream(server).collect { event ->
                when (event) {
                    is SseHub.SseEvent.Notification -> {
                        SseHub.events.tryEmit(event)
                        maybeNotify(event.payload)
                    }
                    is SseHub.SseEvent.Chat -> SseHub.events.tryEmit(event)
                    // #467: сигналинг звонка — напрямую в CallManager (буфер 64 теряет пачку ICE), без уведомления.
                    is SseHub.SseEvent.Call -> app.container.calls.onSseCall(event.payload)
                    is SseHub.SseEvent.Connected -> {
                        app.container.calls.onSseConnected()
                        // New connection: suppress the unread snapshot replay.
                        streamStartedAtMs = System.currentTimeMillis()
                        // #48: UI перечитает сервер при (пере)подключении — события могли потеряться.
                        SseHub.events.tryEmit(event)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        streamJob?.cancel()
        stateJob?.cancel()
        scope.cancel()
        SseHub.connectionState.value = SseConnectionState.DISCONNECTED
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceCompat.startForeground(
                this, SERVICE_NOTIF_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SERVICE_NOTIF_ID, notification)
        }
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE, getString(R.string.daemon_service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.daemon_text_connected) }
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MESSAGES, getString(R.string.daemon_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = getString(R.string.daemon_channel_desc) }
        )
    }

    private fun statusNotification(state: SseConnectionState): Notification {
        val text = when (state) {
            SseConnectionState.CONNECTED -> getString(R.string.daemon_text_connected)
            SseConnectionState.CONNECTING -> getString(R.string.daemon_text_connecting)
            SseConnectionState.DISCONNECTED -> getString(R.string.daemon_text_disconnected)
        }
        val intent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentTitle(getString(R.string.daemon_title))
            .setContentText(text)
            .setContentIntent(intent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private suspend fun maybeNotify(payload: NotificationPayload) {
        val chatId = payload.chatId ?: return
        if (SseHub.isChatOnScreen(chatId)) return
        // #7/#85: чат замьючен — системное уведомление не показываем, непрочитанное остаётся в чате.
        if (payload.muted) {
            payload.id?.let { markShown(it) }
            return
        }
        // Already notified in this session (e.g. SSE replay after reconnect)?
        if (wasShown(payload.id)) return
        val payloadCreatedMs = payload.createdAt?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull()
        }
        if (payloadCreatedMs != null && streamStartedAtMs > 0 &&
            payloadCreatedMs < streamStartedAtMs - 30_000
        ) {
            // Backlog replayed on (re)connect / app entry: it was already
            // delivered before; entering the app must not re-notify it.
            payload.id?.let { markShown(it) }
            return
        }
        val self = api.cachedUser()
        val selfId = self?.id

        // Resolve chat, message, sender (avatar + @nickname + text) best-effort.
        val chat = runCatching { api.chat(chatId) }.getOrNull()
        val message = payload.messageId?.let { mid ->
            runCatching {
                // Notification createdAt is ~message time; fetch a window around it.
                val center = payload.createdAt?.let {
                    runCatching { java.time.Instant.parse(it) }.getOrNull()
                }
                val after = center?.minusSeconds(10)?.toString()
                val found = if (after != null) {
                    api.history(chatId, after = after, limit = 50)
                } else {
                    api.history(chatId, limit = 50)
                }
                found.firstOrNull { it.id == mid }
            }.getOrNull()
        }
        // #468: бабл звонка — не сообщение: об этом уже сообщили звонок/«пропущенный».
        if (ru.spiritus.android.core.call.CallNotifyLogic.skipMessageNotification(message?.call != null && app.container.calls.sawIncoming(message.call.callId))) {
            payload.id?.let { markShown(it) }
            return
        }
        val sender = message?.senderId?.let { sid ->
            chat?.participants?.firstOrNull { it.userId == sid }
        }
        // Fallbacks for DIRECT chats when the message lookup missed.
        val directOther = if (chat?.type == "DIRECT") chat.otherParticipant(selfId) else null
        val senderName = sender?.displayName ?: directOther?.displayName
        val senderUsername = sender?.username ?: directOther?.username
        val senderAvatarUrl = sender?.avatarUrl ?: directOther?.avatarUrl
        // Per-type notification preferences (spec 8.3, local settings).
        val settings = app.container.settings
        val typeEnabled = when (chat?.type) {
            "GROUP" -> settings.notifGroup.first()
            "CHANNEL" -> settings.notifChannel.first()
            else -> settings.notifDm.first()
        }
        // #25: упомянут @ник — уведомляем даже при выключенном типе (предвестник mute B7: в заглушённом чате тоже).
        if (!typeEnabled && !payload.mentioned) return
        val showTextPref = settings.notifShowText.first()
        val chatTitle = chat?.displayTitle(selfId)?.ifBlank { null }
            ?: senderName
            ?: getString(R.string.notif_new_message)
        val bodyText = when {
            chat?.type == "SECRET" -> getString(R.string.secret_placeholder)
            message == null -> getString(R.string.notif_tap_to_open)
            message.deleted -> getString(R.string.chat_deleted_message)
            // #318: присланный фон — «🎨 Фон чата», а не служебная строка.
            ru.spiritus.android.core.ChatBackgroundSpec.parseShare(message.body) != null -> getString(R.string.bg_shared_preview)
            !message.body.isNullOrBlank() && showTextPref -> ru.spiritus.android.ui.CustomEmoji.fallback(TextStyles.preview(message.body))
            !message.body.isNullOrBlank() -> getString(R.string.notif_new_message)
            message.attachments.isNotEmpty() -> {
                val att = message.attachments.first()
                // #42/K00: превью медиа в уведомлении — как в ленте чата
                when {
                    att.isSticker -> getString(R.string.chat_preview_sticker)
                    att.kind == "VIDEO_MESSAGE" -> getString(R.string.chat_preview_video_note)
                    att.kind == "VOICE" || att.isAudio -> {
                        val dur = att.durationSec?.let { formatDuration(it) }
                        // #351: в уведомлении — 🎙 (как значок микрофона в ленте; векторный значок в текст уведомления не встраивается) и время в скобках.
                        if (dur != null && dur.length > 0) getString(R.string.notif_voice, dur)
                        else getString(R.string.notif_voice_plain)
                    }
                    att.isImage -> getString(R.string.chat_preview_photo)
                    att.isVideo -> getString(R.string.chat_preview_video)
                    else -> getString(R.string.chat_preview_file, att.fileName)
                }
            }
            else -> getString(R.string.chat_attachment)
        }
        val whenMs = message?.createdAt?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: payload.createdAt?.let {
            runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: System.currentTimeMillis()

        val avatarBitmap = senderAvatarUrl?.let { url ->
            runCatching {
                val bytes = api.downloadBytes(api.absoluteUrl(url), authenticated = false)
                val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                bmp?.let { b ->
                    val scaled = android.graphics.Bitmap.createScaledBitmap(b, 128, 128, true)
                    if (scaled !== b) b.recycle()
                    scaled
                }
            }.getOrNull()
        }

        // TODO(#126): быстрый ответ слать в message.topicId.
        val intent = PendingIntent.getActivity(
            this, chatId.hashCode(),
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_CHAT_ID, chatId)
                // #579: сообщение из темы форума — тап открывает именно эту тему.
                message?.topicId?.let { putExtra(MainActivity.EXTRA_OPEN_TOPIC_ID, it) }
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val me = androidx.core.app.Person.Builder()
            .setName(self?.displayName ?: "")
            .build()
        val senderPerson = androidx.core.app.Person.Builder()
            .setName(senderName ?: chatTitle)
            .setIcon(avatarBitmap?.let { androidx.core.graphics.drawable.IconCompat.createWithBitmap(it) })
            .build()
        val style = NotificationCompat.MessagingStyle(me)
            .setConversationTitle(if (chat != null && chat.type != "DIRECT") chatTitle else null)
            .addMessage(bodyText, whenMs, senderPerson)

        val builder = NotificationCompat.Builder(this, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_note)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setGroup(MessageNotificationGroup.GROUP_KEY)
            .setStyle(style)
        avatarBitmap?.let { builder.setLargeIcon(it) }
        // Title line for launchers that show contentTitle instead of the style head.
        builder.setContentTitle(
            when {
                chat?.type == "DIRECT" && senderName != null -> senderName
                senderName != null && chatTitle.isNotBlank() && senderName != chatTitle -> "$senderName · $chatTitle"
                else -> chatTitle
            }
        )
        builder.setContentText(bodyText)
        if (!senderUsername.isNullOrBlank()) builder.setSubText("@$senderUsername")

        // #428: пока грузили чат/сообщение/аватарку, пользователь мог открыть этот чат — повторная проверка.
        if (SseHub.isChatOnScreen(chatId)) {
            payload.id?.let { markShown(it) }
            return
        }
        try {
            NotificationManagerCompat.from(this).notify(chatId, chatId.hashCode(), builder.build())
            payload.id?.let { markShown(it) }
            // #49: перестроить сводное «N чатов» поверх группы.
            MessageNotificationGroup.refreshSummary(this)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted: notification is silently dropped by the OS.
        }
    }

    /** Форматирует секунды в формат «мин:сек» (например, «1:30»). */
    private fun formatDuration(sec: Int): String {
        if (sec <= 0) return "0:00"
        val m = sec / 60
        val s = sec % 60
        return "$m:${if (s < 10) "0" else ""}$s"
    }

    companion object {
        const val CHANNEL_SERVICE = "daemon_service"
        const val CHANNEL_MESSAGES = "messages"
        private const val SERVICE_NOTIF_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, SseDaemonService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Foreground-service start can be rejected from the background
                // on newer Android versions; the next app open retries.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SseDaemonService::class.java))
            NotificationManagerCompat.from(context).cancel(SERVICE_NOTIF_ID)
        }
    }
}

/**
 * Restarts the SSE daemon after reboot when the user stayed signed in.
 * (Starting from BOOT_COMPLETED is exempt from background-FGS restrictions
 * on current Android versions; failures are caught and retried on next open.)
 */
class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? SpiritusApp ?: return
        val pending = goAsync()
        Thread {
            try {
                val container = app.container
                // #492: восстанавливаем контекст «сервер + активный аккаунт» в свежем процессе.
                val server = kotlinx.coroutines.runBlocking { container.api.restoreActiveContext() }
                    ?: return@Thread
                val enabled = kotlinx.coroutines.runBlocking { container.settings.daemonEnabled.first() }
                if (enabled && container.sessions.hasSession(server.id, container.api.accountId)) {
                    SseDaemonService.start(context)
                }
            } catch (e: Exception) {
                // ignore: daemon will (re)start on next app open
            } finally {
                pending.finish()
            }
        }.start()
    }
}
