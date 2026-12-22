package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.chats.withCommentThreads

/** #253: место строк «Комментарии канала» в ленте чатов. */
class CommentThreadsTest {
    private fun msg(hour: Int) = MessageResponse(id = "m$hour", chatId = "x", senderId = "u", createdAt = "2026-12-22T%02d:00:00Z".format(hour))
    private fun chat(id: String, hour: Int, pinned: Boolean = false) =
        ChatResponse(id = id, type = "GROUP", lastMessage = msg(hour), pinnedAt = if (pinned) "2026-12-01T00:00:00Z" else null)
    private fun thread(id: String, hour: Int?) = CommentThreadResponse(chatId = id, lastComment = hour?.let { msg(it) })

    private val chats = listOf(chat("pin", 1, pinned = true), chat("a", 12), chat("b", 8))
    private fun keys(threads: List<CommentThreadResponse>, hasMore: Boolean = false) =
        withCommentThreads(chats, threads, hasMore).map { if (it is ChatResponse) it.id else "#" + (it as CommentThreadResponse).chatId }

    @Test fun insertedByTimeBelowPinned() = assertEquals(listOf("pin", "#new", "a", "#mid", "b"), keys(listOf(thread("mid", 10), thread("new", 15))))
    @Test fun withoutCommentsHidden() = assertEquals(listOf("pin", "a", "b"), keys(listOf(thread("x", null))))
    @Test fun oldestWaitsForNextPages() {
        assertEquals(listOf("pin", "a", "b"), keys(listOf(thread("old", 2)), hasMore = true))
        assertEquals(listOf("pin", "a", "b", "#old"), keys(listOf(thread("old", 2))))
    }
}
