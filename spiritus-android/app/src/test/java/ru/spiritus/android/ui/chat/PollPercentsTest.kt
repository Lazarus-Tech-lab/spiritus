package ru.spiritus.android.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** #327: проценты вариантов опроса в сумме дают 100. */
class PollPercentsTest {
    @Test fun sumsTo100() {
        val p = pollPercents(listOf(1, 1, 1))
        assertEquals(100, p.sum())
        assertEquals(listOf(34, 33, 33), p)
    }

    @Test fun noVotes() = assertEquals(listOf(0, 0), pollPercents(listOf(0, 0)))

    @Test fun zeroStaysZero() {
        val p = pollPercents(listOf(2, 0, 1))
        assertEquals(0, p[1])
        assertEquals(100, p.sum())
        assertEquals(listOf(67, 0, 33), p)
    }
}
