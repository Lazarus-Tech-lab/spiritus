package ru.spiritus.android.data

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #428: уведомления подавляются только для открытого чата при приложении на переднем плане. */
class SseHubChatOnScreenTest {
    @After fun tearDown() { SseHub.appInForeground = false; SseHub.openChatId = null }

    @Test fun suppressedOnlyForOpenChatInForeground() {
        SseHub.openChatId = "a"
        SseHub.appInForeground = true
        assertTrue(SseHub.isChatOnScreen("a"))
        assertFalse(SseHub.isChatOnScreen("b"))
        assertFalse(SseHub.isChatOnScreen(null))
    }

    @Test fun notSuppressedInBackground() {
        SseHub.openChatId = "a"
        SseHub.appInForeground = false
        assertFalse(SseHub.isChatOnScreen("a"))
    }
}
