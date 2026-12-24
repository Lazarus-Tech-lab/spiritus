package ru.spiritus.android.core.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.IceServerDto

class IceServerMappingTest {
    @Test fun emptyListMapsToEmpty() {
        assertTrue(mapIceServers(emptyList()).isEmpty())
    }

    @Test fun stunUnchanged() {
        val r = mapIceServers(listOf(IceServerDto(listOf("stun:h:3478"))))
        assertEquals(listOf(IceServerSpec(listOf("stun:h:3478"))), r)
        assertFalse(r[0].insecureTls)
    }

    @Test fun turnKeepsCredentialsAndTlsPolicy() {
        val r = mapIceServers(listOf(IceServerDto(listOf("turn:h:3478?transport=udp", "turn:h:3478?transport=tcp"), "u", "p")))
        assertEquals(1, r.size)
        assertEquals("u", r[0].username)
        assertEquals("p", r[0].credential)
        assertFalse(r[0].insecureTls)
    }

    @Test fun turnsGetsInsecureTls() {
        val r = mapIceServers(listOf(IceServerDto(listOf("turns:h:5349?transport=tcp"), "u", "p")))
        assertEquals(listOf(IceServerSpec(listOf("turns:h:5349?transport=tcp"), "u", "p", insecureTls = true)), r)
    }

    @Test fun mixedEntryIsSplitByTlsPolicy() {
        val r = mapIceServers(listOf(IceServerDto(listOf("turn:h:3478", "turns:h:5349?transport=tcp"), "u", "p")))
        assertEquals(2, r.size)
        assertEquals(listOf("turn:h:3478"), r[0].urls)
        assertFalse(r[0].insecureTls)
        assertEquals(listOf("turns:h:5349?transport=tcp"), r[1].urls)
        assertTrue(r[1].insecureTls)
        assertEquals("p", r[1].credential)
    }

    @Test fun blankValuesAreDropped() {
        val r = mapIceServers(listOf(IceServerDto(emptyList()), IceServerDto(listOf(" ", "stun:h"), "", "")))
        assertEquals(listOf(IceServerSpec(listOf("stun:h"))), r)
    }
}
