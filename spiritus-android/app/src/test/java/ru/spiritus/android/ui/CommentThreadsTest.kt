package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.CommentThreadResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.chats.withCommentThreads

/** #253, #45: строка «Комментарии канала» — сразу под своим каналом. */
class CommentThreadsTest {
    private fun msg(hour: Int) = MessageResponse(id = "m$hour", chatId = "x", senderId = "u", createdAt = "2026-12-22T%02d:00:00Z".format(hour))
    private fun chat(id: String, hour: Int, pinned: Boolean = false) =
        ChatResponse(id = id, type = "GROUP", lastMessage = msg(hour), pinnedAt = if (pinned) "2026-12-01T00:00:00Z" else null)
    private fun thread(id: String, hour: Int?) = CommentThreadResponse(chatId = id, lastComment = hour?.let { msg(it) })

    private val chats = listOf(chat("pin", 1, pinned = true), chat("a", 12), chat("b", 8))
    private fun keys(threads: List<CommentThreadResponse>, hasMore: Boolean = false) =
        withCommentThreads(chats, threads, hasMore).map { if (it is ChatResponse) it.id else "#" + (it as CommentThreadResponse).chatId }

    @Test fun placedRightUnderItsChannel() = assertEquals(listOf("pin", "#pin", "a", "b", "#b"), keys(listOf(thread("b", 10), thread("pin", 15))))
    @Test fun shownEvenWithoutComments() = assertEquals(listOf("pin", "a", "#a", "b"), keys(listOf(thread("a", null))))
    @Test fun channelNotLoadedYetWaits() {
        assertEquals(listOf("pin", "a", "b"), keys(listOf(thread("other", 2)), hasMore = true))
        assertEquals(listOf("pin", "a", "b"), keys(listOf(thread("other", 2))))
    }
}
