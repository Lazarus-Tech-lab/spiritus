package ru.spiritus.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.MessageResponse

/** #274: кто может удалить сообщение. */
class CanDeleteMessageTest {
    private fun msg(sender: String, deleted: Boolean = false) =
        MessageResponse(id = "m", chatId = "c", senderId = sender, body = "x", createdAt = "2026-12-23T10:00:00Z", deleted = deleted)

    @Test fun ownAlways() = assertTrue(canDeleteMessage(msg("me"), "me", "DIRECT", "MEMBER"))

    @Test fun othersInDirectNever() = assertFalse(canDeleteMessage(msg("bob"), "me", "DIRECT", "OWNER"))

    @Test fun othersInGroupOnlyForOwnerOrAdmin() {
        assertTrue(canDeleteMessage(msg("bob"), "me", "GROUP", "OWNER"))
        assertTrue(canDeleteMessage(msg("bob"), "me", "GROUP", "ADMIN"))
        assertFalse(canDeleteMessage(msg("bob"), "me", "GROUP", "MEMBER"))
        assertTrue(canDeleteMessage(msg("bob"), "me", "CHANNEL", "ADMIN"))
        assertFalse(canDeleteMessage(msg("bob"), "me", "CHANNEL", "SUBSCRIBER"))
    }

    @Test fun deletedNever() = assertFalse(canDeleteMessage(msg("me", deleted = true), "me", "GROUP", "OWNER"))
}
