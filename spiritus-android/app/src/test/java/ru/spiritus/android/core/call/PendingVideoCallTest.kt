package ru.spiritus.android.core.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingVideoCallTest {
    @Test fun takesOnlyForBoundCall() {
        val p = PendingVideoCall()
        p.arm(); p.bind("out1")
        assertFalse(p.take("other"))
        assertTrue(p.take("out1"))
        assertFalse(p.take("out1"))
    }

    @Test fun failedStartThenIncomingDoesNotEnableCamera() {
        val p = PendingVideoCall()
        p.arm()          // старт видео-звонка
        p.clear()        // старт не удался / сразу ENDED
        assertFalse(p.take("incoming1"))
        p.bind("incoming1")
        assertFalse(p.take("incoming1"))
    }

    @Test fun unboundNeverTakes() {
        val p = PendingVideoCall()
        p.arm()
        assertFalse(p.take(null))
        assertFalse(p.take("x"))
    }
}
