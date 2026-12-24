package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.core.call.AudioRoute.BLUETOOTH
import ru.spiritus.android.core.call.AudioRoute.EARPIECE
import ru.spiritus.android.core.call.AudioRoute.SPEAKER
import ru.spiritus.android.core.call.AudioRoute.WIRED

class AudioRouteLogicTest {
    @Test fun startsOnEarpiece() {
        val s = AudioRouteLogic.initial(setOf(EARPIECE, SPEAKER))
        assertEquals(EARPIECE, s.selected)
    }

    @Test fun tabletWithoutEarpieceStartsOnSpeaker() {
        assertEquals(SPEAKER, AudioRouteLogic.initial(emptySet()).selected)
        assertEquals(setOf(SPEAKER), AudioRouteLogic.initial(emptySet()).available)
    }

    @Test fun startsOnWiredIfPluggedAndPrefersItOverBluetooth() {
        assertEquals(WIRED, AudioRouteLogic.initial(setOf(EARPIECE, WIRED, BLUETOOTH)).selected)
        assertEquals(BLUETOOTH, AudioRouteLogic.initial(setOf(EARPIECE, BLUETOOTH)).selected)
    }

    @Test fun selectUnavailableIsIgnored() {
        val s = AudioRouteLogic.initial(setOf(EARPIECE))
        assertEquals(s, AudioRouteLogic.select(s, BLUETOOTH))
        assertFalse(BLUETOOTH in s.available)
    }

    @Test fun selectSpeakerRemembersBase() {
        val s = AudioRouteLogic.select(AudioRouteLogic.initial(setOf(EARPIECE)), SPEAKER)
        assertEquals(SPEAKER, s.selected)
        assertEquals(SPEAKER, s.base)
    }

    @Test fun connectingBluetoothAutoSwitches() {
        val s = AudioRouteLogic.onDevicesChanged(AudioRouteLogic.initial(setOf(EARPIECE)), setOf(EARPIECE, BLUETOOTH))
        assertEquals(BLUETOOTH, s.selected)
        assertTrue(BLUETOOTH in s.available)
    }

    @Test fun connectingWiredBeatsBluetooth() {
        val bt = AudioRouteLogic.onDevicesChanged(AudioRouteLogic.initial(setOf(EARPIECE)), setOf(EARPIECE, BLUETOOTH))
        val s = AudioRouteLogic.onDevicesChanged(bt, setOf(EARPIECE, BLUETOOTH, WIRED))
        assertEquals(WIRED, s.selected)
    }

    @Test fun disconnectReturnsToEarpiece() {
        val bt = AudioRouteLogic.onDevicesChanged(AudioRouteLogic.initial(setOf(EARPIECE)), setOf(EARPIECE, BLUETOOTH))
        assertEquals(EARPIECE, AudioRouteLogic.onDevicesChanged(bt, setOf(EARPIECE)).selected)
    }

    @Test fun disconnectReturnsToSpeakerIfUserChoseIt() {
        val spk = AudioRouteLogic.select(AudioRouteLogic.initial(setOf(EARPIECE)), SPEAKER)
        val bt = AudioRouteLogic.onDevicesChanged(spk, setOf(EARPIECE, BLUETOOTH))
        assertEquals(BLUETOOTH, bt.selected)
        assertEquals(SPEAKER, AudioRouteLogic.onDevicesChanged(bt, setOf(EARPIECE)).selected)
    }

    @Test fun disconnectingWiredFallsBackToBluetoothIfPresent() {
        val both = AudioRouteLogic.initial(setOf(EARPIECE, BLUETOOTH, WIRED))
        assertEquals(BLUETOOTH, AudioRouteLogic.onDevicesChanged(both, setOf(EARPIECE, BLUETOOTH)).selected)
    }

    @Test fun unrelatedChangeKeepsSelection() {
        val spk = AudioRouteLogic.select(AudioRouteLogic.initial(setOf(EARPIECE)), SPEAKER)
        assertEquals(SPEAKER, AudioRouteLogic.onDevicesChanged(spk, setOf(EARPIECE)).selected)
    }

    @Test fun manualSpeakerWhileHeadsetStaysUntilNewDevice() {
        val wired = AudioRouteLogic.initial(setOf(EARPIECE, WIRED))
        val spk = AudioRouteLogic.select(wired, SPEAKER)
        assertEquals(SPEAKER, AudioRouteLogic.onDevicesChanged(spk, setOf(EARPIECE, WIRED)).selected)
    }
}
