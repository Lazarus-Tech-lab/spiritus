package ru.spiritus.android.ui.chat

import android.app.Activity
import android.os.SystemClock
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.ui.kit.dp

/** #390: свайп вверх до замка — «липкий», перехват касания после замка запись не отменяет. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class RecordLockTest {
    private class Ends : ComposerActions {
        var cancelled: Boolean? = null
        var locked: Boolean? = null
        override fun onTogglePanel() {}
        override fun onAttach() {}
        override fun onSend() {}
        override fun onCancelReply() {}
        override fun onReplyClick() {}
        override fun onRecordStart(mode: String) = true
        override fun onRecordEnd(mode: String, started: Boolean, cancelled: Boolean, locked: Boolean, heldMs: Long) {
            this.cancelled = cancelled; this.locked = locked
        }
        override fun onRecordZones(cancelled: Boolean, locked: Boolean) {}
        override fun onVoiceAskDiscard() {}
    }

    private fun gesture(vararg moves: Pair<Float, Float>, end: Int = MotionEvent.ACTION_UP): Ends {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val ends = Ends()
        val button = RecordButton(activity, ends)
        val t = SystemClock.uptimeMillis()
        val x0 = 300f; val y0 = 1500f
        fun ev(action: Int, x: Float, y: Float) = MotionEvent.obtain(t, t + 400, action, x, y, 0).also { button.onTouchEvent(it); it.recycle() }
        ev(MotionEvent.ACTION_DOWN, x0, y0)
        var last = x0 to y0
        for ((dx, dy) in moves) { last = (x0 + dx) to (y0 + dy); ev(MotionEvent.ACTION_MOVE, last.first, last.second) }
        ev(end, last.first, last.second)
        return ends
    }

    @Test
    fun swipeUpLocks() {
        val e = gesture(0f to -(RecordButton.LOCK_DISTANCE + 4).dp.toFloat())
        assertEquals(true, e.locked)
        assertEquals(false, e.cancelled)
    }

    @Test
    fun lockStaysWhenFingerSlidesBack() {
        val e = gesture(0f to -(RecordButton.LOCK_DISTANCE + 4).dp.toFloat(), 0f to -10.dp.toFloat(), -(RecordButton.CANCEL_DISTANCE + 20).dp.toFloat() to 0f)
        assertEquals(true, e.locked)
        assertEquals(false, e.cancelled)
    }

    @Test
    fun cancelAfterLockKeepsRecording() {
        val e = gesture(0f to -(RecordButton.LOCK_DISTANCE + 4).dp.toFloat(), end = MotionEvent.ACTION_CANCEL)
        assertEquals(true, e.locked)
        assertFalse(e.cancelled!!)
    }

    @Test
    fun swipeLeftCancels() {
        val e = gesture(-(RecordButton.CANCEL_DISTANCE + 4).dp.toFloat() to 0f)
        assertTrue(e.cancelled!!)
        assertEquals(false, e.locked)
    }

    @Test
    fun shortSwipeUpDoesNotLock() {
        val e = gesture(0f to -(RecordButton.LOCK_DISTANCE - 20).dp.toFloat())
        assertEquals(false, e.locked)
        assertEquals(false, e.cancelled)
    }
}
