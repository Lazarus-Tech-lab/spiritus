package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallSecurityTest {
    private val a = "sha-256 AA:BB:CC:01"
    private val b = "sha-256 11:22:33:FF"

    @Test fun symmetric() {
        assertEquals(CallSecurity.emoji(a, b), CallSecurity.emoji(b, a))
    }

    @Test fun deterministicFourEmoji() {
        val e = CallSecurity.emoji(a, b)
        assertEquals(CallSecurity.COUNT, e.size)
        assertEquals(e, CallSecurity.emoji(a, b))
    }

    @Test fun differentFingerprintChangesResult() {
        assertNotEquals(CallSecurity.emoji(a, b), CallSecurity.emoji(a, "sha-256 99:99:99:99"))
    }

    @Test fun parsesFingerprintFromSdp() {
        val sdp = "v=0\r\nm=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=fingerprint:sha-256 AA:BB\r\na=setup:actpass\r\n"
        assertEquals("sha-256 aa:bb", CallSecurity.fingerprintOf(sdp))
        assertNull(CallSecurity.fingerprintOf("v=0\r\n"))
    }

    @Test fun sdpSymmetricAndEmptyWithoutFingerprint() {
        val l = "a=fingerprint:sha-256 AA:BB\r\n"
        val r = "a=fingerprint:sha-256 CC:DD\r\n"
        assertEquals(CallSecurity.emojiFromSdp(l, r), CallSecurity.emojiFromSdp(r, l))
        assertTrue(CallSecurity.emojiFromSdp(l, null).isEmpty())
        assertTrue(CallSecurity.emojiFromSdp("v=0", r).isEmpty())
    }
}
