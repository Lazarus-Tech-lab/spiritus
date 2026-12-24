package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallReconcileTest {
    private fun local(phase: CallPhase, caller: Boolean = true) = CallState(phase, "c1", caller)
    private fun act(id: String = "c1", dir: String = "OUT", state: String = "RINGING") = ActiveCallInfo(id, dir, state)

    @Test fun foreignActiveCallIsNotTouchedWhenIdle() {
        assertEquals(ReconcileAction.IGNORE, CallReconcile.decide(CallState(), act(dir = "OUT", state = "ACTIVE")))
        assertEquals(ReconcileAction.IGNORE, CallReconcile.decide(CallState(), act(dir = "IN", state = "ACTIVE")))
        assertEquals(ReconcileAction.IGNORE, CallReconcile.decide(CallState(), null))
    }

    @Test fun missedRingingIncomingIsShown() {
        assertEquals(ReconcileAction.SHOW_INCOMING, CallReconcile.decide(CallState(), act(dir = "IN")))
    }

    @Test fun liveCallMissingOnServerEnds() {
        for (p in listOf(CallPhase.OUTGOING, CallPhase.INCOMING, CallPhase.ACTIVE, CallPhase.RECONNECTING)) {
            assertEquals(ReconcileAction.END_LOCAL, CallReconcile.decide(local(p), null))
            assertEquals(ReconcileAction.END_LOCAL, CallReconcile.decide(local(p), act(state = "ENDED")))
            assertEquals(ReconcileAction.END_LOCAL, CallReconcile.decide(local(p), act(id = "other")))
        }
    }

    @Test fun acceptedWhileOffline() {
        assertEquals(ReconcileAction.MARK_ACCEPTED, CallReconcile.decide(local(CallPhase.OUTGOING), act(state = "ACTIVE")))
        assertEquals(ReconcileAction.MARK_ACCEPTED, CallReconcile.decide(local(CallPhase.INCOMING, false), act(dir = "IN", state = "ACTIVE")))
        assertEquals(ReconcileAction.IGNORE, CallReconcile.decide(local(CallPhase.ACTIVE), act(state = "ACTIVE")))
        assertEquals(ReconcileAction.IGNORE, CallReconcile.decide(local(CallPhase.CONNECTING, false), act(dir = "IN", state = "ACTIVE")))
    }

    @Test fun acceptedWithOwnSidIsIgnoredOnlyForCallee() {
        assertTrue(CallReconcile.ignoreAccepted(local(CallPhase.INCOMING, false), "sid1", "sid1"))
        assertFalse(CallReconcile.ignoreAccepted(local(CallPhase.INCOMING, false), "sid2", "sid1"))
        assertFalse(CallReconcile.ignoreAccepted(local(CallPhase.INCOMING, false), null, "sid1"))
        assertFalse(CallReconcile.ignoreAccepted(local(CallPhase.OUTGOING, true), "sid1", "sid1"))
    }

    @Test fun staleResponseIsIgnoredWhenCallStartedAfterRequest() {
        assertTrue(CallReconcile.isStale(requestedAtMs = 100, callCreatedAtMs = 150))
        assertFalse(CallReconcile.isStale(requestedAtMs = 100, callCreatedAtMs = 50))
        assertFalse(CallReconcile.isStale(requestedAtMs = 100, callCreatedAtMs = null))
    }
}
