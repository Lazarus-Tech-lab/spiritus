package ru.spiritus.android.core.cache

/**
 * #24: разбивка кэша по типам и по чатам.
 * Чистая логика без Android — покрывается JVM-тестами; сбор файлов и чтение Room
 * живут в [CacheUsageReader].
 */
object StorageStats {

    const val TYPE_STICKERS = "stickers"
    const val TYPE_VIDEO = "video"
    const val TYPE_IMAGES = "images"
    const val TYPE_OTHER = "other"

    /** Тип файла кэша (ключи AttachmentCache): стикеры живут без расширения (`sticker_<key>`). */
    fun typeBucket(name: String): String {
        val lower = name.lowercase()
        if (lower.startsWith("sticker")) return TYPE_STICKERS
        val ext = lower.substringAfterLast('.', "")
        return when (ext) {
            "webp", "webm" -> TYPE_STICKERS
            "mp4", "mov", "mkv", "3gp", "avi" -> TYPE_VIDEO
            "jpg", "jpeg", "png", "gif", "bmp", "heic", "heif" -> TYPE_IMAGES
            else -> TYPE_OTHER
        }
    }

    /** Санитайзер ключа — как в [ru.spiritus.android.ui.AttachmentCache.file]. */
    fun sanitizeKey(key: String): String = key.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /**
     * Имена файлов, в которые складывается вложение в кэше:
     * скачанный оригинал/расшифрованная копия/частичный файл и постер видео.
     * [stickerId] — если вложение стикер: его ключ (`sticker_<stickerId>`, а при его
     * отсутствии — id вложения), один стикер живёт в кэше один раз на все чаты.
     */
    fun attachmentFileNames(attachmentId: String, stickerId: String? = null): List<String> {
        val id = sanitizeKey(attachmentId)
        val names = mutableListOf(
            "att_$id.enc",
            "att_$id.plain",
            "att_$id.enc.part",
            "videoframe_$id.jpg"
        )
        if (stickerId != null) {
            val key = sanitizeKey(stickerId)
            names += "sticker_$key"
            names += "sticker2_$key"
            names += "stickerframe_$key.jpg"
        }
        return names
    }

    fun breakdown(files: List<CacheFile>, chats: List<ChatCacheFiles>): StorageBreakdown {
        val byType = files.groupBy { it.type }.mapValues { (_, fs) -> fs.sumOf { it.size } }
        val total = files.sumOf { it.size }
        // Файл принадлежит первому чату, у которого он указан: стикер один на все чаты.
        val claimed = mutableSetOf<String>()
        val byChat = chats.mapNotNull { chat ->
            val mine = files.filter { it.name in chat.fileNames && claimed.add(it.name) }
            if (mine.isEmpty()) null
            else ChatCacheUsage(chat.chatId, chat.title, mine.sumOf { it.size }, mine.size)
        }.sortedByDescending { it.size }
        val attributed = byChat.sumOf { it.size }
        return StorageBreakdown(
            total = total,
            byType = byType,
            byChat = byChat,
            other = (total - attributed).coerceAtLeast(0L)
        )
    }
}

/** Один файл кэша: имя в пределах папки, размер и тип из [StorageStats.typeBucket]. */
data class CacheFile(val name: String, val size: Long, val type: String)

/** Файлы, которые относятся к чату (по вложениям его сообщений). */
data class ChatCacheFiles(val chatId: String, val title: String, val fileNames: Set<String>)

data class ChatCacheUsage(val chatId: String, val title: String, val size: Long, val files: Int)

data class StorageBreakdown(
    /** Суммарный размер всех файлов кэша. */
    val total: Long,
    /** Размер по типам: stickers/video/images/other. */
    val byType: Map<String, Long>,
    /** Кэш по чатам, по убыванию размера. */
    val byChat: List<ChatCacheUsage>,
    /** Не отнесено к чатам: аватарки, миниатюры ленты, файлы старее кэша сообщений. */
    val other: Long
)
