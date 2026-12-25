package ru.spiritus.android.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Test

class NowPlayingTrackerTest {
    private val a = NowTrack("A", "One")
    private val b = NowTrack("B", "Two")

    @Test fun firstTrackSentImmediately() {
        val t = NowPlayingTracker()
        assertEquals(NowPlayingAction.Send(a), t.onState(a, true, 0))
    }

    @Test fun sameTrackRenewedEvery30s() {
        val t = NowPlayingTracker()
        t.onState(a, true, 0)
        assertEquals(NowPlayingAction.None, t.onState(a, true, 10_000))
        assertEquals(NowPlayingAction.Send(a), t.onState(a, true, 30_000))
    }

    @Test fun trackChangeSentAtOnce() {
        val t = NowPlayingTracker()
        t.onState(a, true, 0)
        assertEquals(NowPlayingAction.Send(b), t.onState(b, true, 1_000))
    }

    @Test fun pauseClearsAfterGrace() {
        val t = NowPlayingTracker()
        t.onState(a, true, 0)
        assertEquals(NowPlayingAction.None, t.onState(a, false, 5_000))
        assertEquals(NowPlayingAction.None, t.onState(a, false, 34_000))
        assertEquals(NowPlayingAction.Clear, t.onState(null, false, 35_000))
        assertEquals(NowPlayingAction.None, t.onState(null, false, 90_000))
    }

    @Test fun resumeWithinGraceCancelsClear() {
        val t = NowPlayingTracker()
        t.onState(a, true, 0)
        t.onState(a, false, 5_000)
        assertEquals(NowPlayingAction.None, t.onState(a, true, 20_000))
        assertEquals(NowPlayingAction.None, t.onState(a, false, 40_000))
    }

    @Test fun disableClearsOnlyIfSent() {
        val t = NowPlayingTracker()
        assertEquals(NowPlayingAction.None, t.disable())
        t.onState(a, true, 0)
        assertEquals(NowPlayingAction.Clear, t.disable())
        assertEquals(NowPlayingAction.None, t.disable())
    }
}
