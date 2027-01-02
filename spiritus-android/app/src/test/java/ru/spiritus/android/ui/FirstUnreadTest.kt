package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.MessageResponse

/** #349: с какого сообщения открывать чат. */
class FirstUnreadTest {
    private fun m(id: String, sender: String, at: String) = MessageResponse(id = id, chatId = "c", senderId = sender, body = id, createdAt = at)

    private val msgs = listOf(
        m("1", "bob", "2026-12-23T10:00:00Z"),
        m("2", "me", "2026-12-23T10:01:00.5Z"),
        m("3", "bob", "2026-12-23T10:02:00.123456Z"),
        m("4", "bob", "2026-12-23T10:03:00Z"),
    )

    @Test fun firstForeignAfterMark() = assertEquals("3", firstUnreadId(msgs, "me", "2026-12-23T10:01:30Z"))

    @Test fun ownMessagesAreNotUnread() = assertEquals("4", firstUnreadId(msgs, "me", "2026-12-23T10:02:30Z"))

    @Test fun allReadOrNoMark() {
        assertNull(firstUnreadId(msgs, "me", "2026-12-23T10:05:00Z"))
        assertNull(firstUnreadId(msgs, "me", null))
    }

    /** Разное число знаков дробной части: строками "…00.5Z" < "…00.123456Z" было бы неверно. */
    @Test fun comparesAsInstants() = assertEquals("3", firstUnreadId(msgs, "me", "2026-12-23T10:02:00.12Z"))

    /** #679: тема — N-е с конца чужое сообщение, свои и удалённые не считаются. */
    @Test fun topicByCount() {
        assertEquals("4", firstUnreadIdByCount(msgs, "me", 1))
        assertEquals("3", firstUnreadIdByCount(msgs, "me", 2))
        assertEquals("1", firstUnreadIdByCount(msgs, "me", 3))
    }

    @Test fun topicCountBeyondLoadedTakesEarliest() = assertEquals("1", firstUnreadIdByCount(msgs, "me", 50))

    @Test fun topicNoUnread() {
        assertNull(firstUnreadIdByCount(msgs, "me", 0))
        assertNull(firstUnreadIdByCount(emptyList(), "me", 3))
    }

    @Test fun topicSkipsDeleted() {
        val withDeleted = msgs.map { if (it.id == "4") it.copy(deleted = true) else it }
        assertEquals("1", firstUnreadIdByCount(withDeleted, "me", 2))
    }

    @Test fun dividerIndex() {
        assertEquals(2, unreadDividerIndex(listOf("d:x", "1", "2", "3"), "2"))
        assertNull(unreadDividerIndex(listOf("1"), "9"))
        assertNull(unreadDividerIndex(listOf("1"), null))
    }

    @Test fun fitsOnScreen() {
        assertEquals(true, unreadFitsOnScreen(3, 5))
        assertEquals(true, unreadFitsOnScreen(5, 5))
        assertEquals(false, unreadFitsOnScreen(6, 5))
        assertEquals(false, unreadFitsOnScreen(-1, 5))
    }

    @Test fun newSinceLeave() {
        assertEquals(true, hasNewSinceLeave("a", "b"))
        assertEquals(false, hasNewSinceLeave("a", "a"))
        assertEquals(false, hasNewSinceLeave(null, "b"))
    }
}
