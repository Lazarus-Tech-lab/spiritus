package ru.spiritus.android.ui.chat

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.spiritus.android.ui.kit.MenuItem
import ru.spiritus.android.ui.kit.OverlayHost

/** #260: раскладка меню сообщения и снятие размытия. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MessageMenuLayoutTest {
    private fun l(top: Int, bottom: Int, react: Boolean = true) =
        menuLayout(top, bottom, 2000, 100, 300, react, 16, 48, 48)

    @Test fun topMessage_cardBelow_stripAbove() {
        val p = l(300, 500)
        assertFalse(p.overlap)
        assertEquals(516, p.cardTop)
        assertEquals(300 - 16 - 100, p.stripTop)
    }

    @Test fun topMessage_noRoomAbove_stripBelowOverCard() {
        val p = l(60, 200)
        assertFalse(p.overlap)
        assertEquals(216, p.stripTop)
        assertEquals(216 + 116, p.cardTop)
    }

    @Test fun bottomMessage_cardAboveStripOverIt() {
        val p = l(1600, 1900)
        assertFalse(p.overlap)
        assertEquals(1600 - 16 - 300, p.cardTop)
        assertEquals(p.cardTop - 16 - 100, p.stripTop)
    }

    @Test fun middleMessage_noOverlapWithBubble() {
        val p = l(900, 1100)
        assertFalse(p.overlap)
        assertTrue(p.cardTop >= 1100)
        assertTrue(p.stripTop!! + 100 <= 900)
    }

    @Test fun tallMessage_fallbackPinsPanelsToEdges() {
        val p = l(-500, 2500)
        assertTrue(p.overlap)
        assertEquals(48, p.stripTop)
        assertEquals(2000 - 48 - 300, p.cardTop)
        assertEquals(0, p.clipTop)
        assertEquals(2000, p.clipBottom)
    }

    @Test fun tallMessage_fallbackStripStaysAtMessageTop() {
        val p = menuLayout(200, 1900, 2000, 100, 300, true, 16, 48, 48)
        assertTrue(p.overlap)
        assertEquals(216, p.stripTop)
        assertEquals(2000 - 48 - 300, p.cardTop)
    }

    @Test fun topMessage_tightBelow_bothPanelsBelow_noOverlap() {
        val p = menuLayout(40, 100, 560, 100, 300, true, 16, 48, 48)
        assertFalse(p.overlap)
        assertEquals(116, p.stripTop)
        assertEquals(232, p.cardTop)
        assertTrue(p.cardTop + 300 <= 560)
    }

    @Test fun noReactions_noStrip() {
        assertNull(l(300, 500, react = false).stripTop)
    }

    /** Схема App: контент и слой оверлеев — соседи в общем корне. */
    private fun scene(): Triple<Activity, OverlayHost, Pair<FrameLayout, View>> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val appRoot = FrameLayout(activity)
        val content = FrameLayout(activity)
        content.addView(View(activity), FrameLayout.LayoutParams(100, 50))
        val layer = FrameLayout(activity)
        appRoot.addView(content, FrameLayout.LayoutParams(-1, -1))
        appRoot.addView(layer, FrameLayout.LayoutParams(-1, -1))
        activity.setContentView(appRoot)
        return Triple(activity, OverlayHost(layer), content to layer)
    }

    @Test fun blurRemovedAfterDismissAndDismissAll() {
        val (activity, host, views) = scene()
        val (content, layer) = views
        val anchor = content.getChildAt(0)
        val items = listOf(MenuItem("x") {})
        val m = MessageMenu(activity, anchor, listOf("👍"), null, true, items) {}
        host.show(m)
        assertTrue(host.isBlurred(content))
        assertFalse(host.isBlurred(layer))
        m.dismiss(animate = false)
        assertFalse(host.isBlurred(content))
        host.show(MessageMenu(activity, anchor, listOf("👍"), null, true, items) {})
        assertTrue(host.isBlurred(content))
        host.dismissAll()
        assertFalse(host.isBlurred(content))
        assertEquals(0, host.blurredCount)
        assertTrue(host.isEmpty)
    }

    @Test fun newOverlayDuringMenuCloseAnimation_blurStillCleared() {
        val (activity, host, views) = scene()
        val content = views.first
        val anchor = content.getChildAt(0)
        val m = MessageMenu(activity, anchor, listOf("👍"), null, true, listOf(MenuItem("x") {})) {}
        host.show(m)
        m.dismiss() // анимация закрытия идёт, меню ещё в стеке
        host.show(ru.spiritus.android.ui.kit.Dialog(activity, "t"))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
        assertFalse(host.isBlurred(content))
        host.dismissAll()
        assertEquals(0, host.blurredCount)
    }

    /** #509: refresh() перерисовывает копию по актуальному View и меняет её размер, не двигая левый верх. */
    @Test fun refresh_resizesBubbleCopy() {
        val (activity, host, views) = scene()
        val anchor = views.first.getChildAt(0)
        anchor.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(50, View.MeasureSpec.EXACTLY))
        anchor.layout(0, 0, 100, 50)
        val m = MessageMenu(activity, anchor, listOf("👍"), null, true, listOf(MenuItem("x") {}), liveAnchor = { anchor }) {}
        host.show(m)
        val copy = m.view.getChildAt(0).let { (it as FrameLayout).getChildAt(0) }
        val lp0 = copy.layoutParams as FrameLayout.LayoutParams
        val (l, t) = lp0.leftMargin to lp0.topMargin
        anchor.measure(View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(90, View.MeasureSpec.EXACTLY))
        anchor.layout(0, 0, 100, 90)
        m.refresh()
        val lp = copy.layoutParams as FrameLayout.LayoutParams
        assertEquals(90, lp.height)
        assertEquals(l, lp.leftMargin)
        assertEquals(t, lp.topMargin)
    }
}
