package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallVideoStateTest {
    @Test fun roundTrip() {
        for (s in listOf(PeerCam.ON, PeerCam.OFF, PeerCam.PAUSED)) assertEquals(s, parseCam(encodeCam(s)))
    }

    @Test fun unknownEncodedAsOff() {
        assertEquals(PeerCam.OFF, parseCam(encodeCam(PeerCam.UNKNOWN)))
    }

    @Test fun garbageIsNull() {
        assertNull(parseCam(""))
        assertNull(parseCam("not json"))
        assertNull(parseCam("[]"))
        assertNull(parseCam("""{"cam":"weird"}"""))
        assertNull(parseCam("""{"x":1}"""))
        assertNull(parseCam("""{"cam":null}"""))
    }

    @Test fun extraFieldsIgnored() {
        assertEquals(PeerCam.PAUSED, parseCam("""{"cam":"paused","v":2}"""))
    }
}
