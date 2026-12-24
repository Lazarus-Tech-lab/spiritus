package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import ru.spiritus.android.data.CallResponse
import org.junit.Test

class CallHistoryLogicTest {
    private fun call(id: String = "1", dir: String = "IN", reason: String? = null, answered: String? = null, dur: Long = 0) =
        CallResponse(id = id, chatId = "c", peerUserId = "u", direction = dir, state = "ENDED", reason = reason, answeredAt = answered, durationSec = dur)

    @Test fun missedIncoming() {
        assertEquals(CallKind.MISSED, callKind(call(reason = "MISSED")))
        assertEquals(CallKind.MISSED, callKind(call(reason = "DECLINED")))
    }

    @Test fun answeredIncoming() {
        assertEquals(CallKind.INCOMING, callKind(call(reason = "COMPLETED", answered = "2026-01-01T00:00:00Z", dur = 12)))
    }

    @Test fun outgoingStaysOutgoing() {
        assertEquals(CallKind.OUTGOING, callKind(call(dir = "OUT", reason = "MISSED")))
    }

    @Test fun duration() {
        assertEquals("0:07", formatCallDuration(7))
        assertEquals("3:25", formatCallDuration(205))
        assertEquals("1:02:03", formatCallDuration(3723))
        assertEquals("0:00", formatCallDuration(-5))
    }

    @Test fun mergeDedups() {
        val m = mergeCallPages(listOf(call("a"), call("b")), listOf(call("b"), call("c")))
        assertEquals(listOf("a", "b", "c"), m.map { it.id })
    }

    @Test fun privacyDefault() {
        assertEquals("CONTACTS", normalizeCallsPrivacy(null))
        assertEquals("CONTACTS", normalizeCallsPrivacy("X"))
        assertEquals("NOBODY", normalizeCallsPrivacy("NOBODY"))
    }
}
