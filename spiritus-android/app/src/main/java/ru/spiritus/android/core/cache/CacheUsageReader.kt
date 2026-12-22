package ru.spiritus.android.core.cache

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.spiritus.android.legacy.components.AttachmentCache
import java.io.File

/**
 * #24: собирает файлы кэша и раскладывает их по чатам — где взять данные:
 * файлы на диске (вложения + диск-кэш картинок) и Room-кэш ленты (#100),
 * в котором у каждого сообщения известны вложения.
 */
object CacheUsageReader {

    /** Разбивка кэша по типам и чатам. Вызывать вне главного потока. */
    suspend fun compute(context: Context, selfId: String?): StorageBreakdown = withContext(Dispatchers.IO) {
        val files = mutableListOf<CacheFile>()
        // Обе папки кэша: файлы вложений и диск-кэш картинок (весь cacheDir, как в «Очистить кэш»).
        collectFiles(AttachmentCache.dir(context)).forEach { files += it }
        collectFiles(context.cacheDir).forEach { files += it }

        val chats = runCatching { ChatCache.loadChats(context) }.getOrDefault(emptyList())
        val titles = chats.associate { it.id to it.displayTitle(selfId) }
        val messages = runCatching { ChatCache.loadAllMessages(context) }.getOrDefault(emptyMap())

        val chatFiles = messages.map { (chatId, list) ->
            val names = mutableSetOf<String>()
            list.forEach { message ->
                message.attachments.forEach { att ->
                    // Ключ стикера — как в stickerCacheKey: sticker_<stickerId ?: id вложения>.
                    names += StorageStats.attachmentFileNames(
                        att.id,
                        if (att.isSticker) att.stickerId ?: att.id else null
                    )
                }
                // Сообщение-стикер без вложения (старый формат) — тот же ключ sticker_<stickerId>.
                message.stickerId?.let { names += StorageStats.attachmentFileNames("m_$it", it) }
            }
            ChatCacheFiles(chatId, titleFor(context, chatId, titles), names)
        }

        StorageStats.breakdown(files, chatFiles)
    }

    /** Файлы каталога рекурсивно; содержимое imgcache — всегда «изображения» (имена-хеши). */
    private fun collectFiles(dir: File): List<CacheFile> {
        if (!dir.exists()) return emptyList()
        val out = mutableListOf<CacheFile>()
        fun walk(current: File) {
            current.listFiles()?.forEach { child ->
                if (child.isDirectory) {
                    walk(child)
                } else if (child.isFile) {
                    val type = if (current.name == "imgcache") StorageStats.TYPE_IMAGES
                    else StorageStats.typeBucket(child.name)
                    out += CacheFile(child.name, child.length(), type)
                }
            }
        }
        walk(dir)
        return out
    }

    /** Название чата: из списка чатов, иначе из кэша сведений о чате, иначе короткий id. */
    private suspend fun titleFor(context: Context, chatId: String, titles: Map<String, String>): String {
        titles[chatId]?.takeIf { it.isNotBlank() }?.let { return it }
        val info = runCatching { ChatCache.loadChatInfo(context, chatId) }.getOrNull()
        val title = info?.displayTitle(null)?.takeIf { it.isNotBlank() }
        return title ?: chatId.take(8)
    }
}
