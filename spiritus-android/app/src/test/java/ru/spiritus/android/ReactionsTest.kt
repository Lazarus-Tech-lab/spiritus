package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReactionCount
import ru.spiritus.android.ui.chat.QUICK_REACTIONS
import ru.spiritus.android.ui.chat.reactionAfterPick
import ru.spiritus.android.ui.chat.sortedQuickReactions
import ru.spiritus.android.ui.chat.withMyReaction

/** #9: оптимистичное применение реакции совпадает с тем, что вернёт сервер. */
class ReactionsTest {
    private fun msg(vararg r: ReactionCount) =
        MessageResponse(id = "m", chatId = "c", senderId = "u", createdAt = "2026-12-15T10:00:00Z", reactions = r.toList())

    @Test
    fun addFirstReaction() {
        val m = msg().withMyReaction("👍")
        assertEquals(listOf(ReactionCount("👍", 1, true)), m.reactions)
        assertEquals("👍", m.myReaction)
    }

    @Test
    fun joinExistingReaction() {
        val m = msg(ReactionCount("❤️", 2, false)).withMyReaction("❤️")
        assertEquals(listOf(ReactionCount("❤️", 3, true)), m.reactions)
    }

    @Test
    fun switchReactionMovesMyVote() {
        val m = msg(ReactionCount("👍", 1, true), ReactionCount("🔥", 1, false)).withMyReaction("🔥")
        assertEquals(listOf(ReactionCount("🔥", 2, true)), m.reactions)
    }

    @Test
    fun removeKeepsOthers() {
        val m = msg(ReactionCount("👍", 3, true)).withMyReaction(null)
        assertEquals(listOf(ReactionCount("👍", 2, false)), m.reactions)
        assertNull(m.myReaction)
    }

    @Test
    fun pickSameMeansRemove() {
        val m = msg(ReactionCount("👍", 1, true))
        assertNull(m.reactionAfterPick("👍"))
        assertEquals("😂", m.reactionAfterPick("😂"))
    }

    /** #77: расширенный набор и сортировка недавних. */
    @Test
    fun quickReactionsExpanded() {
        assertEquals(14, QUICK_REACTIONS.size)
        assertEquals("👍", QUICK_REACTIONS.first()) // двойной тап ставит именно первую
    }

    @Test
    fun recentsGoFirst() {
        val sorted = sortedQuickReactions(listOf("🔥"), QUICK_REACTIONS)
        assertEquals("🔥", sorted.first())
        assertEquals(QUICK_REACTIONS.size, sorted.size)
        assertEquals(QUICK_REACTIONS.toSet(), sorted.toSet())
    }

    @Test
    fun recentsDoNotDuplicate() {
        val sorted = sortedQuickReactions(listOf("🔥", "🔥", "❤️"), QUICK_REACTIONS)
        assertEquals(listOf("🔥", "❤️"), sorted.take(2))
        assertEquals(QUICK_REACTIONS.size, sorted.size)
    }

    @Test
    fun recentsOutsideBaseIgnored() {
        val sorted = sortedQuickReactions(listOf("🚀"), QUICK_REACTIONS)
        assertEquals(QUICK_REACTIONS, sorted)
    }

    @Test
    fun emptyRecentsKeepsBaseOrder() {
        assertEquals(QUICK_REACTIONS, sortedQuickReactions(emptyList(), QUICK_REACTIONS))
    }
}
