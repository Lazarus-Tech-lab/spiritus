package ru.spiritus.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse

class UnsupportedMessageTest {
    private fun msg(
        body: String? = null,
        deleted: Boolean = false,
        stickerId: String? = null,
        attachments: List<AttachmentResponse> = emptyList()
    ) = MessageResponse(
        id = "m1", chatId = "c1", senderId = "u1", createdAt = "2026-12-21T00:00:00Z",
        body = body, deleted = deleted, stickerId = stickerId, attachments = attachments
    )

    @Test fun emptyMessageIsUnsupported() = assertTrue(msg().isUnsupported)
    @Test fun blankBodyIsUnsupported() = assertTrue(msg(body = "  ").isUnsupported)
    @Test fun textMessageIsSupported() = assertFalse(msg(body = "hi").isUnsupported)
    @Test fun deletedIsNotUnsupported() = assertFalse(msg(deleted = true).isUnsupported)
    @Test fun stickerIsSupported() = assertFalse(msg(stickerId = "s1").isUnsupported)
    @Test fun attachmentIsSupported() = assertFalse(
        msg(attachments = listOf(AttachmentResponse(id = "a", fileName = "f", contentType = "x/y"))).isUnsupported
    )
}
