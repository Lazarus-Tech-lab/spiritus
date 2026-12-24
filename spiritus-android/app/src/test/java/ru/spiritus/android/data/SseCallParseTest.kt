package ru.spiritus.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SseCallParseTest {
    @Test fun incoming() {
        val e = CallSse.parse(
            "call.incoming",
            """{"type":"call.incoming","callId":"c1","chatId":"ch","fromUserId":"u2","state":"RINGING","video":false,"at":"2026-12-24T10:00:00Z"}""",
        )
        assertNotNull(e)
        assertEquals("c1", e!!.payload.callId)
        assertEquals("u2", e.payload.fromUserId)
        assertEquals("RINGING", e.payload.state)
    }

    @Test fun accepted() {
        val e = CallSse.parse("call.accepted", """{"type":"call.accepted","callId":"c1","acceptedSessionId":"s9","unknownField":1}""")
        assertEquals("s9", e!!.payload.acceptedSessionId)
    }

    @Test fun ended() {
        val e = CallSse.parse("call.ended", """{"type":"call.ended","callId":"c1","reason":"DECLINED"}""")
        assertEquals("DECLINED", e!!.payload.reason)
    }

    @Test fun signalOfferAndIce() {
        val offer = CallSse.parse("call.signal", """{"type":"call.signal","callId":"c1","kind":"OFFER","sdp":"v=0\r\n"}""")
        assertEquals("OFFER", offer!!.payload.kind)
        assertEquals("v=0\r\n", offer.payload.sdp)
        val ice = CallSse.parse(
            "call.signal",
            """{"type":"call.signal","callId":"c1","kind":"ICE","candidate":"candidate:1 1 udp 1 1.2.3.4 5 typ host","sdpMid":"0","sdpMLineIndex":0}""",
        )
        assertEquals("0", ice!!.payload.sdpMid)
        assertEquals(0, ice.payload.sdpMLineIndex)
    }

    @Test fun typeFollowsEventNameWhenPayloadDiffers() {
        assertEquals("call.ended", CallSse.parse("call.ended", """{"type":"x","callId":"c1"}""")!!.payload.type)
    }

    @Test fun ignoresOtherAndBrokenEvents() {
        assertNull(CallSse.parse("notification.created", """{"type":"x","callId":"c1"}"""))
        assertNull(CallSse.parse(null, "{}"))
        assertNull(CallSse.parse("call.signal", ""))
        assertNull(CallSse.parse("call.signal", "{oops"))
        assertNull(CallSse.parse("call.signal", """{"type":"call.signal"}""")) // нет callId
    }
}
