package ru.spiritus.android.core.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallNotifyLogicTest {
    private fun missed(prev: CallPhase, now: CallPhase, caller: Boolean, r: CallEndReason?) =
        CallNotifyLogic.shouldNotifyMissed(prev, now, caller, r)

    @Test fun incomingMissedNotifies() = assertTrue(missed(CallPhase.INCOMING, CallPhase.ENDED, false, CallEndReason.MISSED))

    @Test fun callerCancelBeforeAnswerIsMissed() = assertTrue(missed(CallPhase.INCOMING, CallPhase.ENDED, false, CallEndReason.CANCELLED))

    @Test fun ownCancelOfOutgoingIsNotMissed() = assertFalse(missed(CallPhase.OUTGOING, CallPhase.ENDED, true, CallEndReason.CANCELLED))

    @Test fun pendingAnswerAppliesOnlyForIncomingBeforeDeadline() {
        assertTrue(CallNotifyLogic.shouldApplyPendingAnswer(CallPhase.INCOMING, 1000, 500))
        assertFalse(CallNotifyLogic.shouldApplyPendingAnswer(CallPhase.INCOMING, 1000, 1000))
        assertFalse(CallNotifyLogic.shouldApplyPendingAnswer(CallPhase.IDLE, 1000, 500))
        assertFalse(CallNotifyLogic.shouldApplyPendingAnswer(CallPhase.INCOMING, 0, 500))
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
