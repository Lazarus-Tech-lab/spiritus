package ru.spiritus.android.core.cache

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * Вложение очереди исходящих (#31): один файл, который ждёт загрузки.
 * uri — content:// или file://; после первой загрузки файл копируется в хранилище
 * приложения, чтобы очередь пережила перезапуск и перезагрузку устройства.
 * uploadedId — уже загружен на сервере: при повторе грузим только недостающее.
 */
@Serializable
data class PendingAttachment(
    val uri: String,
    val fileName: String,
    val contentType: String,
    /** Файл уже зашифрован (SECRET) — воркер грузит байты как есть, ключ не нужен. */
    val encrypted: Boolean = false,
    /** Незашифрованная копия для превью в ленте (SECRET); null — превью показывать нельзя. */
    val previewUri: String? = null,
    /** id на сервере после успешной загрузки. */
    val uploadedId: String? = null,
    /** Метаданные загрузки: VOICE/VIDEO_MESSAGE (kind, durationSec, waveform). */
    val kind: String? = null,
    val durationSec: Int? = null,
    val waveform: String? = null
)

/**
 * JSON-кодек очереди: чистый (без Android/Room) — покрывается JVM-тестами,
 * как и ChatCacheCodec. Формат может меняться, поэтому ignoreUnknownKeys.
 */
internal object OutboxCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    private val listSerializer = ListSerializer(PendingAttachment.serializer())

    fun encode(attachments: List<PendingAttachment>): String =
        json.encodeToString(listSerializer, attachments)

    fun decode(raw: String): List<PendingAttachment> =
        json.decodeFromString(listSerializer, raw)
}
