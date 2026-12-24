package ru.spiritus.android.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppSseLogicTest {
    private fun run(h: Set<SseHolder>, daemon: Boolean = false, login: Boolean = true) =
        InAppSseLogic.shouldRun(h, daemon, login)

    @Test fun uiHoldsStream() = assertTrue(run(setOf(SseHolder.UI)))

    @Test fun callAloneHoldsStream() = assertTrue(run(setOf(SseHolder.CALL)))

    @Test fun noHoldersNoStream() = assertFalse(run(emptySet()))

    @Test fun uiReleasedCallStillHolds() = assertTrue(run(setOf(SseHolder.CALL)))

    @Test fun daemonOnNeverRunsInApp() {
        assertFalse(run(setOf(SseHolder.UI, SseHolder.CALL), daemon = true))
    }

    @Test fun loggedOutNeverRuns() = assertFalse(run(setOf(SseHolder.UI, SseHolder.CALL), login = false))
}
