package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.cache.CacheFile
import ru.spiritus.android.core.cache.ChatCacheFiles
import ru.spiritus.android.core.cache.StorageStats

/**
 * #24 (B11): разбивка кэша по типам и по чатам на экране «Память».
 */
class StorageStatsTest {

    @Test
    fun typeBucketClassifiesCacheFiles() {
        assertEquals(StorageStats.TYPE_STICKERS, StorageStats.typeBucket("sticker_sk1"))
        assertEquals(StorageStats.TYPE_STICKERS, StorageStats.typeBucket("stickerframe_sk1.jpg"))
        assertEquals(StorageStats.TYPE_VIDEO, StorageStats.typeBucket("att_a1.mp4"))
        assertEquals(StorageStats.TYPE_IMAGES, StorageStats.typeBucket("videoframe_a1.jpg"))
        assertEquals(StorageStats.TYPE_OTHER, StorageStats.typeBucket("att_a1.enc"))
        assertEquals(StorageStats.TYPE_OTHER, StorageStats.typeBucket("noextension"))
    }

    @Test
    fun attachmentFileNamesCoverAllCacheVariants() {
        val names = StorageStats.attachmentFileNames("att 1", "sk 1")
        assertTrue(names.contains("att_att_1.enc"))
        assertTrue(names.contains("att_att_1.plain"))
        assertTrue(names.contains("att_att_1.enc.part"))
        assertTrue(names.contains("videoframe_att_1.jpg"))
        assertTrue(names.contains("sticker_sk_1"))
        assertTrue(names.contains("stickerframe_sk_1.jpg"))
        // Без ключа стикера — только файлы вложения.
        assertEquals(4, StorageStats.attachmentFileNames("a1").size)
    }

    @Test
    fun breakdownSumsTypesAndAttributesFilesToChats() {
        val files = listOf(
            CacheFile("att_a1.mp4", 100, StorageStats.TYPE_VIDEO),
            CacheFile("att_a1.enc", 50, StorageStats.TYPE_OTHER),
            CacheFile("sticker_sk1", 30, StorageStats.TYPE_STICKERS),
            CacheFile("orphan.bin", 20, StorageStats.TYPE_OTHER)
        )
        val chats = listOf(
            ChatCacheFiles("chat1", "Анна", setOf("att_a1.mp4", "att_a1.enc", "sticker_sk1")),
            ChatCacheFiles("chat2", "Борис", setOf("att_missing.mp4")) // файла уже нет в кэше
        )

        val breakdown = StorageStats.breakdown(files, chats)

        assertEquals(200L, breakdown.total)
        assertEquals(200L, breakdown.byType.values.sum())
        assertEquals(1, breakdown.byChat.size)
        assertEquals("Анна", breakdown.byChat[0].title)
        assertEquals(180L, breakdown.byChat[0].size)
        assertEquals(3, breakdown.byChat[0].files)
        // Не отнесено к чатам: файл, которого нет ни в одном закэшированном сообщении.
        assertEquals(20L, breakdown.other)
        assertEquals(breakdown.total, breakdown.byChat.sumOf { it.size } + breakdown.other)
    }

    @Test
    fun sharedStickerIsCountedOnce() {
        val files = listOf(CacheFile("sticker_sk1", 40, StorageStats.TYPE_STICKERS))
        val chats = listOf(
            ChatCacheFiles("chat1", "Анна", setOf("sticker_sk1")),
            ChatCacheFiles("chat2", "Борис", setOf("sticker_sk1"))
        )
        val breakdown = StorageStats.breakdown(files, chats)
        assertEquals(1, breakdown.byChat.size)
        assertEquals(40L, breakdown.byChat[0].size)
        assertEquals(0L, breakdown.other)
    }
}
