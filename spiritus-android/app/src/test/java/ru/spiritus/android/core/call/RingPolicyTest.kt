package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Test

class RingPolicyTest {
    @Test fun normalPlaysSoundAndVibrates() =
        assertEquals(RingDecision(true, true), RingPolicy.decide(RingerMode.NORMAL, true, null))

    @Test fun normalWithoutVibrationSettingOnlySound() =
        assertEquals(RingDecision(true, false), RingPolicy.decide(RingerMode.NORMAL, false, "content://x"))

    @Test fun vibrateModeOnlyVibration() {
        assertEquals(RingDecision(false, true), RingPolicy.decide(RingerMode.VIBRATE, true, null))
        assertEquals(RingDecision(false, false), RingPolicy.decide(RingerMode.VIBRATE, false, null))
    }

    @Test fun silentModeNothing() =
        assertEquals(RingDecision(false, false), RingPolicy.decide(RingerMode.SILENT, true, null))

    @Test fun emptyRingtoneMeansNoSoundButVibration() =
        assertEquals(RingDecision(false, true), RingPolicy.decide(RingerMode.NORMAL, true, ""))
}
