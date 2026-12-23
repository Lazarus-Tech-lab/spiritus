package ru.spiritus.android.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** #329: название трека из имени файла. */
class TrackTitleTest {
    @Test fun artistAndTitle() = assertEquals("Кино" to "Группа крови", trackTitle("Кино - Группа крови.mp3"))
    @Test fun emDash() = assertEquals("Queen" to "Bohemian Rhapsody", trackTitle("Queen — Bohemian Rhapsody.flac"))
    @Test fun noArtist() = assertEquals(null to "track 01", trackTitle("track_01.mp3"))
    @Test fun noExtension() = assertEquals(null to "demo", trackTitle("demo"))
}
