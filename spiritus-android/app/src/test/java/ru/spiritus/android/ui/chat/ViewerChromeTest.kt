package ru.spiritus.android.ui.chat

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** #365: тап по фото прячет элементы просмотра, второй — возвращает. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ViewerChromeTest {
    @Test fun toggleHidesAndShows() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val bar = View(activity)
        root.addView(bar)
        activity.setContentView(root)
        val chrome = ViewerChrome(root) { listOf(bar) }
        chrome.toggle()
        assertTrue(chrome.hidden)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertEquals(View.INVISIBLE, bar.visibility)
        chrome.toggle()
        assertFalse(chrome.hidden)
        assertEquals(View.VISIBLE, bar.visibility)
        chrome.toggle(); chrome.restore()
        assertFalse(chrome.hidden)
    }
}
