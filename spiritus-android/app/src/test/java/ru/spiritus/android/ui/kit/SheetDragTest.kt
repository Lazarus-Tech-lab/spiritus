package ru.spiritus.android.ui.kit

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #307: свайп вниз закрывает лист, но не мешает прокрутке содержимого. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SheetDragTest {
    @Test fun dismissThreshold() {
        assertFalse(shouldDismissSheet(100f, 1000f, 0f))
        assertTrue(shouldDismissSheet(300f, 1000f, 0f))
        assertTrue(shouldDismissSheet(60f, 1000f, 2000f)) // бросок вниз
        assertFalse(shouldDismissSheet(0f, 1000f, 2000f))
    }

    @Test fun scrolledContentBlocksDrag() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val scroll = ScrollView(ctx)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        repeat(20) { col.addView(View(ctx), LinearLayout.LayoutParams(400, 200)) }
        scroll.addView(col)
        val root = FrameLayout(ctx).apply { addView(scroll, FrameLayout.LayoutParams(400, 1000)) }
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 400, 1000)
        assertFalse("у верха — лист можно тянуть", SheetDragFrame.canScrollUpAt(root, 100f, 100f))
        scroll.scrollTo(0, 500)
        assertTrue("прокручено — жест у списка", SheetDragFrame.canScrollUpAt(root, 100f, 100f))
    }
}
