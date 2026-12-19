package ru.spiritus.android.core.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #31: кодек очереди исходящих — запись→чтение без потерь (вложения, метаданные голоса,
 * состояние загрузки) и чтение формата более новой версии приложения.
 */
class OutboxCodecTest {

    @Test
    fun attachmentListRoundTripKeepsUploadState() {
        val attachments = listOf(
            PendingAttachment(
                uri = "content://media/picker/1",
                fileName = "фото.jpg",
                contentType = "image/jpeg"
            ),
            PendingAttachment(
                uri = "/data/app/outbox/row1/att_1.enc",
                fileName = "видео.mp4",
                contentType = "video/mp4",
                encrypted = true,
                previewUri = "/data/app/outbox/row1/src_1_видео.mp4",
                uploadedId = "att-uuid-1",
                kind = "VOICE",
                durationSec = 12,
                waveform = "AQID"
            )
        )

        val decoded = OutboxCodec.decode(OutboxCodec.encode(attachments))

        assertEquals(attachments, decoded)
        assertEquals("att-uuid-1", decoded[1].uploadedId)
        assertTrue(decoded[1].encrypted)
        assertEquals("AQID", decoded[1].waveform)
        assertEquals(12, decoded[1].durationSec)
    }

    @Test
    fun defaultsAreDroppedAndUnknownFieldsIgnored() {
        // encodeDefaults=false: null-поля не пишем; формат более новой версии читаем.
        val encoded = OutboxCodec.encode(
            listOf(PendingAttachment(uri = "file:///a.jpg", fileName = "", contentType = ""))
        )
        assertTrue(!encoded.contains("uploadedId"))
        assertTrue(!encoded.contains("previewUri"))

        val decoded = OutboxCodec.decode(
            """[{"uri":"file:///a.jpg","fileName":"","contentType":"image/jpeg","futureField":7}]"""
        )
        val first = decoded.single()
        assertEquals("file:///a.jpg", first.uri)
        assertNull(first.uploadedId)
        assertEquals("image/jpeg", first.contentType)
    }

    @Test
    fun corruptQueueRowThrowsInsteadOfSilentDataLoss() {
        // Повреждённая строка — исключение: обёртка решает, показывать ли пустой список,
        // молчаливое «пусто» в очереди значило бы потерю неотправленного сообщения.
        var threw = false
        try {
            OutboxCodec.decode("{not json")
        } catch (e: Exception) {
            threw = true
        }
        assertTrue(threw)
    }
}
