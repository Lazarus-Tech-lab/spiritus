package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallStateMachineTest {
    private fun run(start: CallState, vararg inputs: CallInput): Pair<CallState, List<CallEffect>> {
        var s = start
        val fx = ArrayList<CallEffect>()
        for (i in inputs) {
            val step = CallStateMachine.reduce(s, i)
            s = step.state
            fx += step.effects
        }
        return s to fx
    }

    private fun outgoing() = run(CallState(), CallInput.StartOutgoing("c1", "RINGING", null)).first
    private fun incoming() = run(CallState(), CallInput.Incoming("c1")).first
    private fun activeCaller() = run(outgoing(), CallInput.Accepted(1_000), CallInput.IceConnected(2_000)).first
    private fun activeCallee() = run(incoming(), CallInput.LocalAccept(1_000), CallInput.IceConnected(2_000)).first

    @Test fun outgoingAcceptedToConnectingSendsOffer() {
        val (s, fx) = run(outgoing(), CallInput.Accepted(1_000))
        assertEquals(CallPhase.CONNECTING, s.phase)
        assertEquals(1_000 + CallStateMachine.RECONNECT_TIMEOUT_MS, s.deadlineMs)
        assertTrue(CallEffect.CreateAndSendOffer in fx)
    }

    @Test fun iceConnectedBecomesActiveAndKeepsStartTime() {
        val s = activeCaller()
        assertEquals(CallPhase.ACTIVE, s.phase)
        assertEquals(2_000L, s.activeSinceMs)
        assertNull(s.deadlineMs)
    }

    @Test fun immediateBusyEndsWithReason() {
        val s = run(CallState(), CallInput.StartOutgoing("c1", "ENDED", "BUSY")).first
        assertEquals(CallPhase.ENDED, s.phase)
        assertEquals(CallEndReason.BUSY, s.endReason)
    }

    @Test fun calleeAcceptSendsAcceptAndWaitsForOffer() {
        val (s, fx) = run(incoming(), CallInput.LocalAccept(5_000))
        assertEquals(CallPhase.CONNECTING, s.phase)
        assertTrue(CallEffect.SendAccept in fx)
        assertFalse(CallEffect.CreateAndSendOffer in fx)
    }

    @Test fun incomingTimesOutToMissedWithoutServerRequest() {
        val (s0, fx0) = run(CallState(), CallInput.Incoming("c1", now = 1_000))
        assertEquals(1_000 + CallStateMachine.INCOMING_TIMEOUT_MS, s0.deadlineMs)
        assertTrue(CallEffect.StartTicker in fx0)
        val early = CallStateMachine.reduce(s0, CallInput.Tick(1_000 + CallStateMachine.INCOMING_TIMEOUT_MS - 1))
        assertEquals(CallPhase.INCOMING, early.state.phase)
        val late = CallStateMachine.reduce(s0, CallInput.Tick(1_000 + CallStateMachine.INCOMING_TIMEOUT_MS))
        assertEquals(CallPhase.ENDED, late.state.phase)
        assertEquals(CallEndReason.MISSED, late.state.endReason)
        assertTrue(late.effects.none { it is CallEffect.SendHangup || it == CallEffect.SendDecline })
        assertTrue(CallEffect.CloseSession in late.effects)
    }

    @Test fun answeredOnOtherDeviceEndsIncoming() {
        val (s, fx) = run(incoming(), CallInput.Accepted(1))
        assertEquals(CallPhase.ENDED, s.phase)
        assertEquals(CallEndReason.ANSWERED_ELSEWHERE, s.endReason)
        assertTrue(CallEffect.CloseSession in fx)
    }

    @Test fun acceptConflictEndsAsElsewhere() {
        val s = run(incoming(), CallInput.LocalAccept(1), CallInput.AcceptFailed(elsewhere = true)).first
        assertEquals(CallEndReason.ANSWERED_ELSEWHERE, s.endReason)
        val f = run(incoming(), CallInput.LocalAccept(1), CallInput.AcceptFailed(elsewhere = false)).first
        assertEquals(CallEndReason.FAILED, f.endReason)
    }

    @Test fun declineIncomingSendsDecline() {
        val (s, fx) = run(incoming(), CallInput.LocalHangup)
        assertEquals(CallEndReason.DECLINED, s.endReason)
        assertTrue(CallEffect.SendDecline in fx)
    }

    @Test fun cancelOutgoingSendsHangup() {
        val (s, fx) = run(outgoing(), CallInput.LocalHangup)
        assertEquals(CallEndReason.CANCELLED, s.endReason)
        assertTrue(CallEffect.SendHangup(false) in fx)
    }

    @Test fun hangupActiveCompletes() {
        val (s, fx) = run(activeCaller(), CallInput.LocalHangup)
        assertEquals(CallEndReason.COMPLETED, s.endReason)
        assertTrue(CallEffect.SendHangup(false) in fx)
    }

    @Test fun remoteEndedMapsReasonFromAnyLivePhase() {
        for (start in listOf(outgoing(), incoming(), activeCaller(), activeCallee())) {
            val s = run(start, CallInput.RemoteEnded("DECLINED")).first
            assertEquals(CallPhase.ENDED, s.phase)
            assertEquals(CallEndReason.DECLINED, s.endReason)
        }
        assertEquals(CallEndReason.UNKNOWN, run(outgoing(), CallInput.RemoteEnded(null)).first.endReason)
    }

    @Test fun remoteEndedIgnoredWhenIdle() {
        assertEquals(CallPhase.IDLE, run(CallState(), CallInput.RemoteEnded("DECLINED")).first.phase)
    }

    @Test fun callerReconnectRestartsIce() {
        val (s, fx) = run(activeCaller(), CallInput.IceLost(10_000, failed = false))
        assertEquals(CallPhase.RECONNECTING, s.phase)
        assertEquals(10_000 + CallStateMachine.RECONNECT_TIMEOUT_MS, s.deadlineMs)
        assertTrue(CallEffect.IceRestart in fx)
    }

    @Test fun calleeReconnectOnlyWaits() {
        val (s, fx) = run(activeCallee(), CallInput.IceLost(10_000, failed = true))
        assertEquals(CallPhase.RECONNECTING, s.phase)
        assertFalse(CallEffect.IceRestart in fx)
        assertTrue(CallEffect.StartTicker in fx)
    }

    @Test fun reconnectedKeepsOriginalActiveStart() {
        val s = run(activeCaller(), CallInput.IceLost(10_000, false), CallInput.IceConnected(12_000)).first
        assertEquals(CallPhase.ACTIVE, s.phase)
        assertEquals(2_000L, s.activeSinceMs)
        assertNull(s.deadlineMs)
    }

    @Test fun reconnectTimeoutHangsUpFailed() {
        val lost = run(activeCaller(), CallInput.IceLost(10_000, false)).first
        val early = CallStateMachine.reduce(lost, CallInput.Tick(10_000 + CallStateMachine.RECONNECT_TIMEOUT_MS - 1))
        assertEquals(CallPhase.RECONNECTING, early.state.phase)
        val late = CallStateMachine.reduce(lost, CallInput.Tick(10_000 + CallStateMachine.RECONNECT_TIMEOUT_MS))
        assertEquals(CallPhase.ENDED, late.state.phase)
        assertEquals(CallEndReason.FAILED, late.state.endReason)
        assertTrue(CallEffect.SendHangup(true) in late.effects)
        assertTrue(CallEffect.CloseSession in late.effects)
    }

    @Test fun calleeTimeoutAlsoHangsUpFailed() {
        val lost = run(activeCallee(), CallInput.IceLost(10_000, true)).first
        val late = CallStateMachine.reduce(lost, CallInput.Tick(40_000))
        assertTrue(CallEffect.SendHangup(true) in late.effects)
    }

    @Test fun connectingTimeoutFails() {
        val s = run(outgoing(), CallInput.Accepted(0)).first
        val late = CallStateMachine.reduce(s, CallInput.Tick(CallStateMachine.RECONNECT_TIMEOUT_MS))
        assertEquals(CallEndReason.FAILED, late.state.endReason)
    }

    @Test fun callerRepeatsRestartPeriodically() {
        val lost = run(activeCaller(), CallInput.IceLost(10_000, false)).first
        val none = CallStateMachine.reduce(lost, CallInput.Tick(10_000 + CallStateMachine.RESTART_INTERVAL_MS - 1))
        assertTrue(none.effects.isEmpty())
        val again = CallStateMachine.reduce(lost, CallInput.Tick(10_000 + CallStateMachine.RESTART_INTERVAL_MS))
        assertEquals(listOf<CallEffect>(CallEffect.IceRestart), again.effects)
        assertEquals(10_000 + CallStateMachine.RESTART_INTERVAL_MS, again.state.lastRestartMs)
    }

    @Test fun snapshotWithoutServerCallEndsLiveCall() {
        val s = run(activeCaller(), CallInput.Snapshot(exists = false)).first
        assertEquals(CallPhase.ENDED, s.phase)
        assertEquals(activeCaller(), run(activeCaller(), CallInput.Snapshot(exists = true)).first)
        // Исходящий и входящий без звонка на сервере завершаются (POST в полёте CallManager отсекает сам).
        assertEquals(CallPhase.ENDED, run(outgoing(), CallInput.Snapshot(false)).first.phase)
        assertEquals(CallPhase.ENDED, run(incoming(), CallInput.Snapshot(false)).first.phase)
    }

    @Test fun outgoingTimesOutWithoutAnswer() {
        val start = run(CallState(), CallInput.StartOutgoing("c1", "RINGING", null, now = 10_000))
        assertTrue(CallEffect.StartTicker in start.second)
        val early = run(start.first, CallInput.Tick(10_000 + CallStateMachine.OUTGOING_TIMEOUT_MS - 1))
        assertEquals(CallPhase.OUTGOING, early.first.phase)
        val (s, fx) = run(start.first, CallInput.Tick(10_000 + CallStateMachine.OUTGOING_TIMEOUT_MS))
        assertEquals(CallPhase.ENDED, s.phase)
        assertTrue(CallEffect.SendHangup(false) in fx)
        assertTrue(CallEffect.CloseSession in fx)
    }

    @Test fun resetOnlyFromEnded() {
        assertEquals(CallPhase.ACTIVE, run(activeCaller(), CallInput.Reset).first.phase)
        val ended = run(activeCaller(), CallInput.LocalHangup, CallInput.Reset).first
        assertEquals(CallState(), ended)
    }

    @Test fun secondCallIgnoredWhileBusy() {
        val s = run(activeCaller(), CallInput.Incoming("c2")).first
        assertEquals("c1", s.callId)
    }

    @Test fun endReasonMapping() {
        assertEquals(CallEndReason.MISSED, endReasonOf("missed"))
        assertEquals(CallEndReason.UNKNOWN, endReasonOf("???"))
    }
}
