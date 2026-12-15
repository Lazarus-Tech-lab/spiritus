package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.ui.findActiveMention
import ru.spiritus.android.ui.findMentionSpans
import ru.spiritus.android.ui.filterMentionCandidates

/** #27: токены подсказки, подсветка по участникам и ранжирование кандидатов. */
class MentionsLogicTest {

    private fun participant(id: String, username: String, name: String = username) =
        ParticipantResponse(userId = id, username = username, displayName = name)

    private val participants = listOf(
        participant("u1", "alice"),
        participant("u2", "bob", "Боб"),
        participant("u3", "carol", "Кэрол")
    )

    @Test
    fun activeMentionAtCursor() {
        val text = "привет @bo"
        val found = findActiveMention(text, text.length)
        assertEquals(7, found?.start)
        assertEquals(text.length, found?.end)
        assertEquals("bo", found?.query)
    }

    @Test
    fun activeMentionEmptyQueryAndMidTextEdit() {
        val atEnd = findActiveMention("пиши @", 6)
        assertEquals("", atEnd?.query)
        // курсор внутри уже набранного ника: диапазон захватывает весь токен
        val mid = findActiveMention("@bobxyz", 2)
        assertEquals(0, mid?.start)
        assertEquals(7, mid?.end)
        assertEquals("b", mid?.query)
    }

    @Test
    fun notAMention() {
        assertNull(findActiveMention("bob@example.com", 15)) // e-mail
        assertNull(findActiveMention("просто текст", 5))
        // второй @ подряд: перед ним не символ ника — это валидный старт упоминания
        assertEquals("bob", findActiveMention("@@bob", 5)?.query)
        assertEquals(1, findActiveMention("@@bob", 5)?.start)
    }

    @Test
    fun spansMatchParticipantsCaseInsensitive() {
        val spans = findMentionSpans("(@Bob), @carol и @stranger, bob@alice", participants)
        assertEquals(2, spans.size)
        assertEquals("u2", spans[0].userId)
        assertEquals("u3", spans[1].userId)
        assertEquals(1, spans[0].start)
        assertEquals(5, spans[0].end)
    }

    @Test
    fun candidatesExcludeSelfAndRankPrefixFirst() {
        val all = filterMentionCandidates(participants, selfId = "u1", query = "")
        assertEquals(listOf("u2", "u3"), all.map { it.userId })

        val byName = filterMentionCandidates(participants, selfId = "u1", query = "боб")
        assertEquals(listOf("u2"), byName.map { it.userId })

        // префикс username бьёт подстроку displayName другого участника
        val ranked = filterMentionCandidates(
            listOf(participant("u2", "bob", "Алиса"), participant("u3", "bobby", "Зоя")),
            selfId = "u1", query = "bob"
        )
        assertEquals(listOf("u2", "u3"), ranked.map { it.userId })

        assertEquals(emptyList<ParticipantResponse>(), filterMentionCandidates(participants, "u1", "никого"))
    }
}
