package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.AttachmentResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount

/** #101: действия над одним выбранным сообщением (нижняя панель). */
class ChatSelectionTest {

    private fun message(
        body: String? = "привет",
        senderId: String = "me",
        deleted: Boolean = false,
        attachments: List<AttachmentResponse> = emptyList(),
        reactions: List<ReactionCount> = emptyList()
    ) = MessageResponse(
        id = "m1",
        chatId = "c1",
        senderId = senderId,
        body = body,
        createdAt = "2026-12-17T10:00:00Z",
        deleted = deleted,
        attachments = attachments,
        reactions = reactions
    )

    @Test
    fun toggleAddsAndRemovesId() {
        assertEquals(setOf("m1"), setOf<String>().toggle("m1"))
        assertEquals(emptySet<String>(), setOf("m1").toggle("m1"))
    }

    @Test
    fun ownTextInGroup() {
        val actions = availableMessageActions(
            message(),
            MessageActionContext(isOwn = true, chatType = "GROUP", canPost = true)
        )
        assertEquals(
            listOf(
                MessageAction.REPLY,
                MessageAction.EDIT,
                MessageAction.COPY,
                MessageAction.PIN,
                MessageAction.RECEIPTS
            ),
            actions
        )
    }

    @Test
    fun deletedHasNoActions() {
        val actions = availableMessageActions(
            message(deleted = true),
            MessageActionContext(isOwn = true, chatType = "GROUP", canPost = true)
        )
        assertTrue(actions.isEmpty())
    }

    @Test
    fun secretOwnMessageHasNoEdit() {
        val actions = availableMessageActions(
            message(body = "секрет"),
            MessageActionContext(isOwn = true, chatType = "SECRET", canPost = true)
        )
        assertFalse(MessageAction.EDIT in actions)
    }

    @Test
    fun otherDirectMediaWithReactions() {
        val actions = availableMessageActions(
            message(
                body = null,
                senderId = "other",
                attachments = listOf(
                    AttachmentResponse(id = "a1", fileName = "photo.jpg", contentType = "image/jpeg")
                ),
                reactions = listOf(ReactionCount(emoji = "👍", count = 1, mine = false))
            ),
            MessageActionContext(
                isOwn = false,
                chatType = "DIRECT",
                canPost = true,
                singleAttachment = true
            )
        )
        assertTrue(MessageAction.REPLY in actions)
        assertTrue(MessageAction.PIN in actions)
        assertTrue(MessageAction.REACTIONS in actions)
        assertTrue(MessageAction.SAVE_MEDIA in actions)
        assertTrue(MessageAction.OPEN_MEDIA in actions)
        assertFalse(MessageAction.EDIT in actions)
        assertFalse(MessageAction.RECEIPTS in actions)
        assertFalse(MessageAction.COPY in actions)
    }
}
