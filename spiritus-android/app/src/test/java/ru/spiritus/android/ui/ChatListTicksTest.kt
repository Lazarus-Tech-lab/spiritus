package ru.spiritus.android.ui


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.MessageResponse

/** Галочки прочтения в списке чатов (вместо кружка-папки). */
class ChatListTicksTest {

    private fun msg(senderId: String, deleted: Boolean = false, readByAll: Boolean = false) = MessageResponse(
        id = "m1", chatId = "c1", senderId = senderId, createdAt = "2026-12-20T10:00:00Z",
        deleted = deleted, isReadByAll = readByAll,
    )

    @Test
    fun myUnreadMessageGivesDelivered() {
        assertEquals(ChatListTicks.DELIVERED, chatListTicks(msg("me"), "me", "DIRECT"))
    }

    @Test
    fun myReadMessageGivesRead() {
        assertEquals(ChatListTicks.READ, chatListTicks(msg("me", readByAll = true), "me", "DIRECT"))
    }

    @Test
    fun othersMessageGivesNothing() {
        assertNull(chatListTicks(msg("other"), "me", "DIRECT"))
        assertNull(chatListTicks(msg("other", readByAll = true), "me", "GROUP"))
    }

    @Test
    fun deletedOrNullLastGivesNothing() {
        assertNull(chatListTicks(null, "me", "DIRECT"))
        assertNull(chatListTicks(msg("me", deleted = true), "me", "DIRECT"))
    }

    @Test
    fun selfChatAndUnknownSelfGivesNothing() {
        assertNull(chatListTicks(msg("me", readByAll = true), "me", "SELF"))
        assertNull(chatListTicks(msg("me"), null, "DIRECT"))
    }

    @org.junit.Test fun channelHasNoTicks() {
        val m = ru.spiritus.android.data.MessageResponse(id = "m", chatId = "c", senderId = "me", createdAt = "2026-12-23T00:00:00Z")
        org.junit.Assert.assertNull(chatListTicks(m, "me", "CHANNEL"))
    }
}
