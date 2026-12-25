package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelecomPolicyTest {
    private fun act(prev: CallPhase, now: CallPhase, r: CallEndReason? = null) = TelecomPolicy.action(prev, now, r)

    @Test fun disabledSwitchDoesNotUseTelecom() = assertFalse(TelecomPolicy.shouldUse(false, 34, false))
    @Test fun enabledOnModernSdkUsesTelecom() = assertTrue(TelecomPolicy.shouldUse(true, 34, false))
    @Test fun oldSdkFallsBack() = assertFalse(TelecomPolicy.shouldUse(true, 25, false))
    @Test fun failedForCallFallsBack() = assertFalse(TelecomPolicy.shouldUse(true, 34, true))

    @Test fun incomingIsRinging() = assertEquals(TelecomAction.Ringing, act(CallPhase.IDLE, CallPhase.INCOMING))
    @Test fun outgoingIsDialing() = assertEquals(TelecomAction.Dialing, act(CallPhase.IDLE, CallPhase.OUTGOING))
    @Test fun activeFromConnecting() = assertEquals(TelecomAction.Active, act(CallPhase.CONNECTING, CallPhase.ACTIVE))
    @Test fun reconnectingKeepsActive() = assertEquals(TelecomAction.None, act(CallPhase.ACTIVE, CallPhase.RECONNECTING))
    @Test fun backToActiveIsNoop() = assertEquals(TelecomAction.None, act(CallPhase.RECONNECTING, CallPhase.ACTIVE))
    @Test fun connectingAndIdleAreNeutral() {
        assertEquals(TelecomAction.None, act(CallPhase.INCOMING, CallPhase.CONNECTING))
        assertEquals(TelecomAction.None, act(CallPhase.ENDED, CallPhase.IDLE))
    }
    @Test fun samePhaseIsDeduplicated() = assertEquals(TelecomAction.None, act(CallPhase.ENDED, CallPhase.ENDED, CallEndReason.FAILED))

    @Test fun endedMapsReasons() {
        val m = mapOf(
            CallEndReason.COMPLETED to TelecomCause.REMOTE,
            CallEndReason.DECLINED to TelecomCause.REJECTED,
            CallEndReason.CANCELLED to TelecomCause.CANCELED,
            CallEndReason.MISSED to TelecomCause.MISSED,
            CallEndReason.BUSY to TelecomCause.BUSY,
            CallEndReason.FAILED to TelecomCause.ERROR,
            CallEndReason.ANSWERED_ELSEWHERE to TelecomCause.ANSWERED_ELSEWHERE,
            CallEndReason.UNKNOWN to TelecomCause.OTHER,
        )
        for ((r, c) in m) assertEquals(TelecomAction.Disconnect(c), act(CallPhase.ACTIVE, CallPhase.ENDED, r))
        assertEquals(TelecomAction.Disconnect(TelecomCause.OTHER), act(CallPhase.ACTIVE, CallPhase.ENDED, null))
    }

    @Test fun completedLocalVsRemote() {
        assertEquals(TelecomAction.Disconnect(TelecomCause.LOCAL), TelecomPolicy.action(CallPhase.ACTIVE, CallPhase.ENDED, CallEndReason.COMPLETED, local = true))
        assertEquals(TelecomAction.Disconnect(TelecomCause.REMOTE), TelecomPolicy.action(CallPhase.ACTIVE, CallPhase.ENDED, CallEndReason.COMPLETED, local = false))
    }

    @Test fun newCallDetectedAlsoFromEndedWithoutIdle() {
        assertTrue(TelecomPolicy.isNewCall(CallPhase.ENDED, CallPhase.INCOMING))
        assertTrue(TelecomPolicy.isNewCall(CallPhase.ENDED, CallPhase.OUTGOING))
        assertTrue(TelecomPolicy.isNewCall(CallPhase.IDLE, CallPhase.INCOMING))
        assertFalse(TelecomPolicy.isNewCall(CallPhase.OUTGOING, CallPhase.OUTGOING))
        assertFalse(TelecomPolicy.isNewCall(CallPhase.INCOMING, CallPhase.ACTIVE))
        assertFalse(TelecomPolicy.isNewCall(CallPhase.ACTIVE, CallPhase.ENDED))
    }

    @Test fun answerOnlyWhenIncoming() {
        assertTrue(TelecomPolicy.shouldAccept(CallPhase.INCOMING))
        assertFalse(TelecomPolicy.shouldAccept(CallPhase.ACTIVE))
        assertFalse(TelecomPolicy.shouldAccept(CallPhase.CONNECTING))
    }

    @Test fun hangupIsIdempotent() {
        assertTrue(TelecomPolicy.shouldHangup(CallPhase.ACTIVE))
        assertTrue(TelecomPolicy.shouldHangup(CallPhase.INCOMING))
        assertFalse(TelecomPolicy.shouldHangup(CallPhase.ENDED))
        assertFalse(TelecomPolicy.shouldHangup(CallPhase.IDLE))
    }
}
