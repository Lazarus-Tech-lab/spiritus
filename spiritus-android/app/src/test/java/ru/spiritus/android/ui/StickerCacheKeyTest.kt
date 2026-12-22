package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.data.AttachmentResponse

/**
 * #100: стикеры в чате должны кэшироваться один раз на стикер, а не на каждую отправку —
 * ключ кэша по stickerId (снапшот-вложение id новый при каждой отправке).
 */
class StickerCacheKeyTest {

    private fun att(id: String, stickerId: String?, contentType: String = "video/webm") = AttachmentResponse(
        id = id,
        kind = "STICKER",
        fileName = "sticker",
        contentType = contentType,
        stickerId = stickerId
    )

    @Test
    fun prefersStickerIdOverSnapshotId() {
        assertEquals("sticker_sk1", stickerCacheKey(att(id = "att-1", stickerId = "sk1")))
    }

    @Test
    fun fallsBackToAttachmentIdWithoutStickerId() {
        // Старый сервер не присылает stickerId — ключуем по id вложения, как раньше.
        assertEquals("sticker_att-2", stickerCacheKey(att(id = "att-2", stickerId = null)))
    }

    @Test
    fun sameStickerInDifferentChatsSharesOneCacheEntry() {
        val a = stickerCacheKey(att(id = "uuid-a", stickerId = "sk9"))
        val b = stickerCacheKey(att(id = "uuid-b", stickerId = "sk9"))
        assertEquals(a, b)
    }

    @Test
    fun keyDoesNotDependOnContentType() {
        // Один и тот же стикер (WebP нового формата или старый WebM) должен попасть в один файл кэша.
        val image = stickerCacheKey(att(id = "a1", stickerId = "sk1", contentType = "image/webp"))
        val video = stickerCacheKey(att(id = "a2", stickerId = "sk1", contentType = "video/webm"))
        assertEquals(image, video)
    }
}
