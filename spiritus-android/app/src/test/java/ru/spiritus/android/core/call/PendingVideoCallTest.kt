package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingVideoCallTest {
    @Test fun takesOnlyForBoundCall() {
        val p = PendingVideoCall()
        p.arm(); p.bind("out1")
        assertFalse(p.take("other"))
        assertTrue(p.take("out1"))
        assertFalse(p.take("out1"))
    }

    @Test fun failedStartThenIncomingDoesNotEnableCamera() {
        val p = PendingVideoCall()
        p.arm()          // старт видео-звонка
        p.clear()        // старт не удался / сразу ENDED
        assertFalse(p.take("incoming1"))
        p.bind("incoming1")
        assertFalse(p.take("incoming1"))
    }

    @Test fun unboundNeverTakes() {
        val p = PendingVideoCall()
        p.arm()
        assertFalse(p.take(null))
        assertFalse(p.take("x"))
    }

    private object A { val NONE = PendingVideoCall.Action.NONE; val START_TIMER = PendingVideoCall.Action.START_TIMER; val CANCEL_TIMER = PendingVideoCall.Action.CANCEL_TIMER }

    @Test fun failedStartEndedClears() {
        val p = PendingVideoCall(); p.arm()
        assertEquals(A.CANCEL_TIMER, p.onTransition(CallPhase.ENDED, ""))
        assertFalse(p.isArmed)
    }

    @Test fun incomingAfterFailedStartDoesNotEnableCamera() {
        val p = PendingVideoCall(); p.arm()
        p.onTransition(CallPhase.ENDED, "")
        p.onTransition(CallPhase.INCOMING, "in1")
        assertFalse(p.take("in1"))
    }

    @Test fun idleSnapshotDuringStartingKeepsFlag() {
        val p = PendingVideoCall(); p.arm()
        assertEquals(A.NONE, p.onTransition(CallPhase.IDLE, null))
        assertTrue(p.isArmed)
        p.bind("out1")
        assertEquals(A.NONE, p.onTransition(CallPhase.OUTGOING, "out1"))
        assertTrue(p.isArmed)
    }

    @Test fun timerStartsOnlyAfterAnswer_lateAnswerStillEnables() {
        val p = PendingVideoCall(); p.arm(); p.bind("out1")
        // 30 с гудков: таймер не идёт, флаг жив
        assertEquals(A.NONE, p.onTransition(CallPhase.OUTGOING, "out1"))
        assertEquals(A.START_TIMER, p.onTransition(CallPhase.CONNECTING, "out1"))
        assertEquals(A.NONE, p.onTransition(CallPhase.ACTIVE, "out1"))
        assertTrue(p.take("out1"))
    }

    @Test fun endedOrOtherCallClearsBound() {
        val p = PendingVideoCall(); p.arm(); p.bind("out1")
        assertEquals(A.CANCEL_TIMER, p.onTransition(CallPhase.ENDED, "out1"))
        p.arm(); p.bind("out2")
        assertEquals(A.CANCEL_TIMER, p.onTransition(CallPhase.INCOMING, "in9"))
        assertFalse(p.isArmed)
    }
}
