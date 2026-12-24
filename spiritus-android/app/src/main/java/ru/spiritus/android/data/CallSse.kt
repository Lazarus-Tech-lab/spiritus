package ru.spiritus.android.data

import kotlinx.serialization.json.Json

/** #467: разбор SSE-событий звонков (`call.incoming|accepted|ended|signal`). */
object CallSse {
    val NAMES = setOf("call.incoming", "call.accepted", "call.ended", "call.signal")

    private val json = Json { ignoreUnknownKeys = true }

    /** null — не событие звонка, пустой или битый payload. */
    fun parse(eventName: String?, payload: String): SseHub.SseEvent.Call? {
        if (eventName == null || eventName !in NAMES || payload.isBlank()) return null
        return runCatching { json.decodeFromString<CallEvent>(payload) }
            .getOrNull()
            ?.let { SseHub.SseEvent.Call(if (it.type == eventName) it else it.copy(type = eventName)) }
    }
}
