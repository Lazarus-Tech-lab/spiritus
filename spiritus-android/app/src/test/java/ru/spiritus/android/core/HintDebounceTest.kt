package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

class HintDebounceTest {
    @Test fun waitsFullDelayAfterChange() {
        val d = HintDebounce(300)
        d.onText("при", 1000)
        assertEquals(300, d.remaining(1000))
        assertEquals(100, d.remaining(1200))
        assertEquals(0, d.remaining(1300))
        assertEquals(0, d.remaining(5000))
    }

    @Test fun changeRestartsTimer() {
        val d = HintDebounce(300)
        d.onText("п", 0)
        d.onText("пр", 200)
        assertEquals(300, d.remaining(200))
        assertEquals(100, d.remaining(400))
    }

    @Test fun sameTextDoesNotRestart() {
        val d = HintDebounce(300)
        d.onText("пр", 0)
        d.onText("пр", 200)
        assertEquals(100, d.remaining(200))
    }

    @Test fun defaultIs600() = assertEquals(600L, HintDebounce.DELAY_MS)
}
