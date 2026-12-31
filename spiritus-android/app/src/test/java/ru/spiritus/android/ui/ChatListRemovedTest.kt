package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.ui.chats.withoutChat

/** #605: удалённый чат сразу уходит из ленты. */
class ChatListRemovedTest {
    private fun chat(id: String) = ChatResponse(id = id, type = "GROUP")

    @Test
    fun removesOnlyGivenChat() {
        val list = listOf(chat("a"), chat("b"), chat("c"))
        assertEquals(listOf("a", "c"), withoutChat(list, "b").map { it.id })
    }

    @Test
    fun unknownIdKeepsList() {
        val list = listOf(chat("a"))
        assertEquals(list, withoutChat(list, "x"))
    }
}
