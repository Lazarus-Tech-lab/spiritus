package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.spiritus.android.legacy.normalizeServerUrl

class ServerUrlTest {

    @Test
    fun keepsOriginAndStripsPath() {
        assertEquals("https://example.org", normalizeServerUrl("https://example.org/api/chats"))
        assertEquals("http://192.168.1.10:8080", normalizeServerUrl("http://192.168.1.10:8080/"))
    }

    @Test
    fun addsSchemeWhenMissing() {
        assertEquals("http://192.168.1.10:8080", normalizeServerUrl("192.168.1.10:8080"))
        assertEquals("http://localhost:8080", normalizeServerUrl("localhost:8080"))
        assertEquals("https://chat.example.org", normalizeServerUrl("chat.example.org"))
    }

    @Test
    fun rejectsGarbage() {
        assertNull(normalizeServerUrl(""))
        assertNull(normalizeServerUrl("ftp://example.org"))
        assertNull(normalizeServerUrl("://no-host"))
    }
}
