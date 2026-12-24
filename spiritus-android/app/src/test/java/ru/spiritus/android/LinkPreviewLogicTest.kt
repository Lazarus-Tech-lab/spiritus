package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.ui.isOpenableWebUrl
import ru.spiritus.android.ui.linkPreviewImagePath

class LinkPreviewLogicTest {
    @Test fun schemes() {
        assertTrue(isOpenableWebUrl("https://example.com/a"))
        assertTrue(isOpenableWebUrl(" HTTP://example.com"))
        assertFalse(isOpenableWebUrl("javascript:alert(1)"))
        assertFalse(isOpenableWebUrl("intent://x"))
        assertFalse(isOpenableWebUrl("https://"))
        assertFalse(isOpenableWebUrl(null))
    }

    @Test fun imagePath() {
        assertEquals("/api/chats/c/messages/m/link-preview/image", linkPreviewImagePath("c", "m"))
    }
}
