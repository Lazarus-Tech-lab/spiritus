package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #318: описание фона — JSON для сервера и текст «Поделиться». */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34], application = android.app.Application::class)
class ChatBackgroundSpecTest {
    @Test
    fun jsonRoundTrip() {
        val s = ChatBackgroundSpec(type = "gradient", color = "#FF112233", color2 = "#FF445566", angle = 45, dim = 0.3f)
        assertEquals(s, ChatBackgroundSpec.fromJson(s.toJson()))
    }

    @Test
    fun rejectsUnknownOrIncomplete() {
        assertNull(ChatBackgroundSpec.fromJson("{\"type\":\"video\"}"))
        assertNull(ChatBackgroundSpec.fromJson("{\"type\":\"image\"}")) // картинка без вложения
        assertNull(ChatBackgroundSpec.fromJson("not json"))
    }

    @Test
    fun shareRoundTrip() {
        val s = ChatBackgroundSpec(type = "image", attachmentId = "a1", blur = 0.5f)
        val text = ChatBackgroundSpec.shareText(s)
        assertTrue(text.startsWith(ChatBackgroundSpec.SHARE_PREFIX))
        assertEquals(s, ChatBackgroundSpec.parseShare(text))
        assertNull(ChatBackgroundSpec.parseShare("просто текст"))
        assertNull(ChatBackgroundSpec.parseShare(ChatBackgroundSpec.SHARE_PREFIX + "!!!"))
    }

    @Test
    fun parsesColors() {
        assertEquals(0xFF112233.toInt(), ChatBackgroundSpec.parseColor("#112233"))
        assertEquals(0x80112233.toInt(), ChatBackgroundSpec.parseColor("#80112233"))
        assertEquals("#FF112233", ChatBackgroundSpec.colorString(0xFF112233.toInt()))
    }
}
