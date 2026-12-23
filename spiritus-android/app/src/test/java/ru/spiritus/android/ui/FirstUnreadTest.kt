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
}
