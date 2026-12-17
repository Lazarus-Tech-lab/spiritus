package ru.spiritus.android.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #11: разбор .ping от дистрибьютора UnifiedPush — мусор не должен ронять приёмник. */
class PushPingTest {

    @Test
    fun parsesValidPing() {
        val ping = parsePushPing("""{"chatId":"c-1","messageId":"m-1"}""")
        assertEquals("c-1", ping?.chatId)
        assertEquals("m-1", ping?.messageId)
    }

    @Test
    fun ignoresUnknownFields() {
        val ping = parsePushPing("""{"chatId":"c-1","messageId":"m-1","extra":"x"}""")
        assertEquals("c-1", ping?.chatId)
        assertEquals("m-1", ping?.messageId)
    }

    @Test
    fun garbageReturnsNull() {
        assertNull(parsePushPing("not json"))
        assertNull(parsePushPing(""))
        assertNull(parsePushPing("   "))
        assertNull(parsePushPing(null))
        assertNull(parsePushPing("{}"))
    }
}