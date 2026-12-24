package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallNotifyLogicTest {
    private fun missed(prev: CallPhase, now: CallPhase, caller: Boolean, r: CallEndReason?) =
        CallNotifyLogic.shouldNotifyMissed(prev, now, caller, r)

    @Test fun incomingMissedNotifies() = assertTrue(missed(CallPhase.INCOMING, CallPhase.ENDED, false, CallEndReason.MISSED))

    @Test fun callerCancelBeforeAnswerIsMissed() = assertTrue(missed(CallPhase.INCOMING, CallPhase.ENDED, false, CallEndReason.CANCELLED))

    @Test fun ownCancelOfOutgoingIsNotMissed() = assertFalse(missed(CallPhase.OUTGOING, CallPhase.ENDED, true, CallEndReason.CANCELLED))

    private fun apply(phase: CallPhase, id: String?, p: PendingAnswer?, now: Long) =
        CallNotifyLogic.shouldApplyPendingAnswer(phase, id, p, now)

    @Test fun pendingAnswerAppliesOnlyForSameIdBeforeDeadline() {
        val p = PendingAnswer("A", 1000)
        assertTrue(apply(CallPhase.INCOMING, "A", p, 500))
        assertFalse(apply(CallPhase.INCOMING, "A", p, 1000))
        assertFalse(apply(CallPhase.IDLE, "A", p, 500))
        assertFalse(apply(CallPhase.INCOMING, "A", null, 500))
        assertFalse(apply(CallPhase.INCOMING, null, p, 500))
    }

    @Test fun pendingAnswerForForeignIdIsIgnored() {
        assertFalse(apply(CallPhase.INCOMING, "B", PendingAnswer("A", 1000), 500))
    }

    @Test fun cancelledAThenBWithinWindowIsNotAnswered() {
        var p: PendingAnswer? = PendingAnswer("A", 15_000)
        p = CallNotifyLogic.clearPendingOnPhase(p, CallPhase.ENDED, "A")
        assertEquals(null, p)
        assertFalse(apply(CallPhase.INCOMING, "B", p, 5_000))
    }

    @Test fun endOfOtherCallKeepsPending() {
        val p = PendingAnswer("A", 15_000)
        assertEquals(p, CallNotifyLogic.clearPendingOnPhase(p, CallPhase.ENDED, "B"))
        assertEquals(p, CallNotifyLogic.clearPendingOnPhase(p, CallPhase.INCOMING, "A"))
    }

    @Test fun sseHeldWhileCallLive() {
        for (p in listOf(CallPhase.OUTGOING, CallPhase.INCOMING, CallPhase.CONNECTING, CallPhase.ACTIVE, CallPhase.RECONNECTING)) assertTrue("$p", CallNotifyLogic.holdSseForCall(p))
        assertFalse(CallNotifyLogic.holdSseForCall(CallPhase.IDLE))
        assertFalse(CallNotifyLogic.holdSseForCall(CallPhase.ENDED))
    }

    @Test fun otherReasonsDoNot() {
        for (r in listOf(CallEndReason.ANSWERED_ELSEWHERE, CallEndReason.DECLINED, CallEndReason.FAILED, CallEndReason.UNKNOWN, null)) {
            assertFalse("$r", missed(CallPhase.INCOMING, CallPhase.ENDED, false, r))
        }
    }

    @Test fun outgoingTimeoutIsNotMissedForMe() = assertFalse(missed(CallPhase.OUTGOING, CallPhase.ENDED, true, CallEndReason.MISSED))

    @Test fun onlyFromIncoming() = assertFalse(missed(CallPhase.ACTIVE, CallPhase.ENDED, false, CallEndReason.MISSED))

    @Test fun callBubbleSkipsMessageNotification() {
        assertTrue(CallNotifyLogic.skipMessageNotification(true))
        assertFalse(CallNotifyLogic.skipMessageNotification(false))
    }

    @Test fun incomingNotificationOnlyInBackground() {
        assertTrue(CallNotifyLogic.shouldShowIncomingNotification(CallPhase.INCOMING, false))
        assertFalse(CallNotifyLogic.shouldShowIncomingNotification(CallPhase.INCOMING, true))
        assertFalse(CallNotifyLogic.shouldShowIncomingNotification(CallPhase.ACTIVE, false))
        assertFalse(CallNotifyLogic.shouldShowIncomingNotification(CallPhase.ENDED, false))
    }

    @Test fun lockscreenFlagsOnlyWithCallScreen() {
        assertTrue(CallNotifyLogic.keepOverLockscreen(CallPhase.ACTIVE, true, false))
        assertFalse(CallNotifyLogic.keepOverLockscreen(CallPhase.ACTIVE, false, true))
        assertTrue(CallNotifyLogic.keepOverLockscreen(CallPhase.INCOMING, false, false))
        assertFalse(CallNotifyLogic.keepOverLockscreen(CallPhase.INCOMING, false, true))
        assertFalse(CallNotifyLogic.keepOverLockscreen(CallPhase.IDLE, true, false))
        assertFalse(CallNotifyLogic.keepOverLockscreen(CallPhase.ENDED, true, false))
    }

    @Test fun incomingShownOnlyInIncomingPhase() {
        assertTrue(CallNotifyLogic.showIncoming(CallPhase.INCOMING))
        assertFalse(CallNotifyLogic.showIncoming(CallPhase.CONNECTING))
    }
}
