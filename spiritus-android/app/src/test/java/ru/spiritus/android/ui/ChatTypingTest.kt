package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.data.ParticipantResponse

/** #60: подпись «печатает…» — личка, 1/2/3+ имён, пустое/неизвестное имя, выбор имени участника. */
class ChatTypingTest {

    /** Строки как в strings_realtime.xml (русские). */
    private val res = TypingStrings(
        plain = "печатает…",
        named = { "%s печатает…".format(it) },
        pair = { a, b -> "%s и %s печатают…".format(a, b) },
        // В реальных строках форма plurals уже выбрана Android; здесь — форма «other» (как в тесте).
        more = { name, n -> "%s и ещё %d печатают…".format(name, n) },
        someone = "Кто-то печатает…",
    )

    @Test
    fun emptyNamesGivesNull() {
        assertNull(typingLabel(emptyList(), false, res))
        assertNull(typingLabel(emptyList(), true, res))
    }

    @Test
    fun privateChatHasNoNames() {
        assertEquals("печатает…", typingLabel(listOf("Аня"), true, res))
        assertEquals("печатает…", typingLabel(listOf("Аня", "Борис"), true, res))
    }

    @Test
    fun oneName() {
        assertEquals("Аня печатает…", typingLabel(listOf("Аня"), false, res))
    }

    @Test
    fun twoNames() {
        assertEquals("Аня и Борис печатают…", typingLabel(listOf("Аня", "Борис"), false, res))
    }

    @Test
    fun threeOrMoreNamesUsePlurals() {
        // 3 печатающих: первое имя + «ещё 2» (всего 3)
        assertEquals("Аня и ещё 2 печатают…", typingLabel(listOf("Аня", "Борис", "Вера"), false, res))
        assertEquals("Аня и ещё 5 печатают…", typingLabel(listOf("Аня") + (1..5).map { "u$it" }, false, res))
    }

    @Test
    fun blankOrUnknownNameGivesSomeone() {
        assertEquals("Кто-то печатает…", typingLabel(listOf(null), false, res))
        assertEquals("Кто-то печатает…", typingLabel(listOf(""), false, res))
        assertEquals("Кто-то печатает…", typingLabel(listOf("  "), false, res))
        assertEquals("Кто-то печатает…", typingLabel(listOf(null, ""), false, res))
    }

    @Test
    fun knownNamesSurviveAmongBlank() {
        assertEquals("Аня печатает…", typingLabel(listOf(null, "Аня", ""), false, res))
        assertEquals("Аня и Борис печатают…", typingLabel(listOf("Аня", null, "Борис"), false, res))
    }

    @Test
    fun namesFromParticipantsWithUsernameFallback() {
        val p = listOf(
            ParticipantResponse(userId = "u1", username = "alice", displayName = "Аня"),
            ParticipantResponse(userId = "u2", username = "bob", displayName = ""),
        )
        val names = typingNames(listOf("u1", "u2"), p)
        assertEquals(listOf("Аня", "bob"), names)
        assertEquals("Аня и bob печатают…", typingLabel(names, false, res))
    }

    @Test
    fun unknownParticipantIsNull() {
        val p = listOf(ParticipantResponse(userId = "u1", username = "alice", displayName = "Аня"))
        val names = typingNames(listOf("u1", "u9"), p)
        assertEquals(listOf("Аня", null), names)
        assertEquals("Аня печатает…", typingLabel(names, false, res))
        assertEquals("Кто-то печатает…", typingLabel(typingNames(listOf("u9"), p), false, res))
    }
}
