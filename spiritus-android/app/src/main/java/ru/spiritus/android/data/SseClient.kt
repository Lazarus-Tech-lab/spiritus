package ru.spiritus.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import ru.spiritus.android.core.ServerConfig
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class SseConnectionState { DISCONNECTED, CONNECTING, CONNECTED }

/**
 * In-app event hub shared by the background daemon service and the UI.
 * The daemon emits [SseEvent.Notification]s; the UI collects them to refresh
 * chat lists/history while the app is in the foreground.
 */
object SseHub {
    val connectionState = MutableStateFlow(SseConnectionState.DISCONNECTED)

    sealed interface SseEvent {
        data class Notification(val payload: NotificationPayload) : SseEvent
        /** Правка, удаление, прочтение, «печатает…» (#4). */
        data class Chat(val payload: ChatEventPayload) : SseEvent
        /** #467: сигналинг звонка; в [SseHub.events] не попадает — демон отдаёт его в CallManager напрямую. */
        data class Call(val payload: CallEvent) : SseEvent
        data object Connected : SseEvent
    }

    val events = MutableSharedFlow<SseEvent>(extraBufferCapacity = 64, replay = 0)

    /**
     * Тикает при каждом возврате приложения на передний план (#48, страховка на случай
     * пропущенных SSE-событий): подписавшиеся экраны перечитывают профиль/список чатов/ленту.
     * Поднимается из MainActivity.onStart; начальное значение 0 — не событие.
     */
    val foregroundTick = MutableStateFlow(0L)

    /** Chat currently open in the UI (system notifications are suppressed for it). */
    @Volatile
    var openChatId: String? = null

    @Volatile
    var appInForeground: Boolean = false
        set(v) { field = v; appForegroundFlow.value = v }

    /** #468: то же, что [appInForeground], но как поток (уведомление входящего звонка реагирует на уход в фон). */
    val appForegroundFlow = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** #428: чат открыт на экране при приложении на переднем плане — уведомления о нём не показываем. */
    fun isChatOnScreen(chatId: String?): Boolean =
        chatId != null && appInForeground && openChatId == chatId
}

/**
 * Minimal Server-Sent Events client over OkHttp (no extra dependency):
 * the notification service exposes `GET /api/events/stream` and accepts the
 * access token as `?access_token=` (EventSource-style) or a Bearer header.
 *
 * Auto-reconnects with exponential backoff; refreshes the access token on 401
 * via [onUnauthorized] so a token that aged out (15 min TTL) recovers.
 */
class SseClient(
    private val api: ApiClient,
    private val accessTokenProvider: suspend () -> String?,
    private val onUnauthorized: suspend () -> Boolean
) {
    private val json = Json { ignoreUnknownKeys = true }

    private fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .sslSocketFactory(api.certMonitor.socketFactory, api.certMonitor.trustManager)
        .hostnameVerifier(api.certMonitor.hostnameVerifier)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // SSE stream: no read timeout
        .build()

    fun stream(server: ServerConfig): Flow<SseHub.SseEvent> = flow {
        var backoffMs = 1_000L
        val maxBackoffMs = 30_000L
        while (true) {
            SseHub.connectionState.value = SseConnectionState.CONNECTING
            ru.spiritus.android.core.AppLog.i("sse", "connecting")
            try {
                val token = accessTokenProvider()
                val url = server.sseUrl.trimEnd('/') +
                    "/api/events/stream?snapshot=1&access_token=" +
                    URLEncoder.encode(token ?: "", "UTF-8")
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "text/event-stream")
                    .header("Cache-Control", "no-cache")
                    .apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }
                    .get()
                    .build()
                httpClient().newCall(request).execute().use { response ->
                    if (response.code == 401) {
                        // Token expired: refresh once and reconnect immediately.
                        if (onUnauthorized()) {
                            backoffMs = 1_000L
                            return@use
                        }
                        throw IllegalStateException("SSE 401 after refresh")
                    }
                    if (!response.isSuccessful) {
                        throw IllegalStateException("SSE HTTP ${response.code}")
                    }
                    SseHub.connectionState.value = SseConnectionState.CONNECTED
                    ru.spiritus.android.core.AppLog.i("sse", "connected")
                    backoffMs = 1_000L
                    emit(SseHub.SseEvent.Connected)
                    val source = response.body?.source()
                        ?: throw IllegalStateException("SSE empty body")
                    var eventName: String? = null
                    val data = StringBuilder()
                    while (!source.exhausted()) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> {
                                // dispatch buffered event
                                val name = eventName
                                val payloadText = data.toString()
                                eventName = null
                                data.setLength(0)
                                if (name == "notification.created" && payloadText.isNotBlank()) {
                                    runCatching {
                                        json.decodeFromString<NotificationPayload>(payloadText)
                                    }.onSuccess { emit(SseHub.SseEvent.Notification(it)) }
                                } else if (name == "notification.snapshot" && payloadText.isNotBlank()) {
                                    // #576: снапшот непрочитанных одним массивом → те же события по одному.
                                    runCatching {
                                        json.decodeFromString<List<NotificationPayload>>(payloadText)
                                    }.onSuccess { list -> list.forEach { emit(SseHub.SseEvent.Notification(it)) } }
                                } else if (name in CallSse.NAMES) {
                                    CallSse.parse(name, payloadText)?.let { emit(it) }
                                } else if (name in ChatEventPayload.ALL && payloadText.isNotBlank()) {
                                    runCatching {
                                        json.decodeFromString<ChatEventPayload>(payloadText)
                                    }.onSuccess { emit(SseHub.SseEvent.Chat(it)) }
                                }
                            }
                            line.startsWith(":") -> Unit // heartbeat comment
                            line.startsWith("event:") -> eventName = line.removePrefix("event:").trim()
                            line.startsWith("data:") -> {
                                if (data.isNotEmpty()) data.append('\n')
                                data.append(line.removePrefix("data:").trimStart())
                            }
                            line.startsWith("id:") || line.startsWith("retry:") -> Unit
                        }
                    }
                    throw IllegalStateException("SSE stream closed")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ru.spiritus.android.core.AppLog.w("sse", "stream error, retry in ${backoffMs}ms", e)
                // fall through to backoff
            }
            SseHub.connectionState.value = SseConnectionState.DISCONNECTED
            ru.spiritus.android.core.AppLog.i("sse", "disconnected")
            // Джиттер ±20 %: после рестарта сервера клиенты не переподключаются толпой (ROADMAP 3.2).
            delay((backoffMs * (0.8 + Math.random() * 0.4)).toLong())
            backoffMs = (backoffMs * 2).coerceAtMost(maxBackoffMs)
        }
    }.flowOn(Dispatchers.IO)
}
