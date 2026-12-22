package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.ui.chat.WaveformCodec

class WaveformCodecTest {
    @Test
    fun silenceAndPeakAreNormalized() {
        assertEquals(0f, WaveformCodec.normalizeAmplitude(0), 0f)
        assertEquals(1f, WaveformCodec.normalizeAmplitude(32767), 0.001f)
        assertTrue(WaveformCodec.normalizeAmplitude(1000) in 0.1f..0.9f)
    }

    @Test
    fun encodeLimitsToHundredPointsAndKeepsPeaks() {
        val levels = List(1000) { if (it == 537) 1f else 0.1f }
        val decoded = WaveformCodec.decode(WaveformCodec.encode(levels))!!
        assertEquals(WaveformCodec.MAX_POINTS, decoded.size)
        assertEquals(1f, decoded.max(), 0.01f)
    }

    @Test
    fun shortRecordingIsKeptAsIs() {
        val levels = listOf(0f, 0.5f, 1f)
        val decoded = WaveformCodec.decode(WaveformCodec.encode(levels))!!
        assertEquals(3, decoded.size)
        assertEquals(0.5f, decoded[1], 0.01f)
    }

    @Test
    fun sliceFollowsTrim() {
        val levels = List(100) { it / 100f }
        val s = WaveformCodec.slice(levels, 0.25f, 0.5f)
        assertEquals(25, s.size)
        assertEquals(0.25f, s.first(), 0.001f)
    }

    @Test
    fun badInputDecodesToNull() {
        assertNull(WaveformCodec.decode(null))
        assertNull(WaveformCodec.decode("%%%"))
        assertNull(WaveformCodec.encode(emptyList()))
    }
}
