package ru.spiritus.android.push

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Payload push-.ping от дистрибьютора UnifiedPush (#11): только id чата и сообщения,
 * без текста — приватность сохраняется, уведомление рисует дистрибьютор.
 */
@Serializable
data class PushPing(val chatId: String, val messageId: String)

private val pingJson = Json { ignoreUnknownKeys = true }

/** Разбор .ping: мусор, пустая строка или неполный JSON → null (пуш не должен ронять приёмник). */
fun parsePushPing(raw: String?): PushPing? =
    raw?.takeIf { it.isNotBlank() }
        ?.let { runCatching { pingJson.decodeFromString<PushPing>(it) }.getOrNull() }