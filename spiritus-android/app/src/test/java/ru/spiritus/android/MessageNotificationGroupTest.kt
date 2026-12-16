package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.service.MessageNotificationGroup

/** #49: строки сводного уведомления — без пустых, без дублей, не больше max. */
class MessageNotificationGroupTest {
    @Test
    fun blankTitlesRemoved() {
        assertEquals(
            listOf("Аня", "Борис"),
            MessageNotificationGroup.summaryLines(listOf("  ", "Аня", "", "Борис"))
        )
    }

    @Test
    fun duplicatesRemoved() {
        assertEquals(
            listOf("Аня", "Борис"),
            MessageNotificationGroup.summaryLines(listOf("Аня", "Аня", "Борис"))
        )
    }

    @Test
    fun truncatedToMax() {
        assertEquals(
            listOf("a", "b", "c"),
            MessageNotificationGroup.summaryLines(listOf("a", "b", "c", "d", "e"), max = 3)
        )
    }

    @Test
    fun shortListKeptAsIs() {
        assertEquals(listOf("a"), MessageNotificationGroup.summaryLines(listOf("a", "a", " ")))
    }
}