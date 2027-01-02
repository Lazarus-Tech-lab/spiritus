package ru.spiritus.android.nowplaying

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingAppsTest {
    private val yt = "com.google.android.youtube"
    private val spotify = "com.spotify.music"

    private data class S(val pkg: String, val playing: Boolean)
    private fun pick(items: List<S>, o: Set<String>) = NowPlayingApps.pickSource(items, { it.pkg }, { it.playing }, o)

    @Test fun defaultsMusicSelectedOthersNot() {
        assertTrue(NowPlayingApps.isSelected(spotify, emptySet()))
        assertFalse(NowPlayingApps.isSelected(yt, emptySet()))
        assertFalse(NowPlayingApps.isSelected("com.android.chrome", emptySet()))
        assertFalse(NowPlayingApps.isSelected("com.unknown.app", emptySet()))
    }

    @Test fun groupsDoNotOverlap() {
        assertTrue((NowPlayingApps.KNOWN_MUSIC intersect NowPlayingApps.KNOWN_OTHER.toSet()).isEmpty())
    }

    @Test fun overridesWin() {
        assertTrue(NowPlayingApps.isSelected(yt, setOf("+" + yt)))
        assertFalse(NowPlayingApps.isSelected(spotify, setOf("-" + spotify)))
    }

    @Test fun toggleStoresOnlyDeviationFromDefault() {
        val on = NowPlayingApps.toggle(emptySet(), yt, true)
        assertEquals(setOf("+" + yt), on)
        assertEquals(emptySet<String>(), NowPlayingApps.toggle(on, yt, false))
        val off = NowPlayingApps.toggle(emptySet(), spotify, false)
        assertEquals(setOf("-" + spotify), off)
        assertEquals(emptySet<String>(), NowPlayingApps.toggle(off, spotify, true))
    }

    @Test fun playingYoutubeAndSelectedMusicPicksMusic() {
        assertEquals(spotify, pick(listOf(S(yt, true), S(spotify, true)), emptySet())?.pkg)
    }

    @Test fun onlyUnselectedPlayingGivesNull() {
        assertNull(pick(listOf(S(yt, true), S(spotify, false)), emptySet()))
    }

    @Test fun unselectingPlayingAppGivesNull() {
        assertNull(pick(listOf(S(spotify, true)), NowPlayingApps.toggle(emptySet(), spotify, false)))
    }

    @Test fun selectingYoutubeMakesItSource() {
        assertEquals(yt, pick(listOf(S(yt, true)), setOf("+" + yt))?.pkg)
    }
}
