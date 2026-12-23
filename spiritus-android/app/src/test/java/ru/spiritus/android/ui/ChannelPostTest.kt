package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.MessageResponse

/** #404: просмотры поста компактно; реакции на пост канала анонимны (кроме модераторов). */
class ChannelPostTest {
    @Test
    fun compactCounts() {
        assertEquals("0", compactCount(0))
        assertEquals("999", compactCount(999))
        assertEquals("1K", compactCount(1_000))
        assertEquals("1.2K", compactCount(1_234))
        assertEquals("15K", compactCount(15_400))
        assertEquals("1.3M", compactCount(1_250_000))
        assertEquals("2M", compactCount(2_000_000))
    }

    @Test
    fun reactorsVisibility() {
        val post = MessageResponse(id = "p", chatId = "c", senderId = "a", createdAt = "2026-12-24T10:00:00Z")
        val comment = post.copy(id = "k", parentMessageId = "p")
        assertFalse(canSeeReactors(post, "CHANNEL", "SUBSCRIBER"))
        assertFalse(canSeeReactors(post, "CHANNEL", null))
        assertTrue(canSeeReactors(post, "CHANNEL", "ADMIN"))
        assertTrue(canSeeReactors(post, "CHANNEL", "OWNER"))
        assertTrue(canSeeReactors(comment, "CHANNEL", null)) // комментарии — как в группе
        assertTrue(canSeeReactors(post, "GROUP", null))
    }
}
