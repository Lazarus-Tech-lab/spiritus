package ru.spiritus.android.ui.snapshots

import android.app.Application
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.spiritus.android.R
import ru.spiritus.android.ui.call.callRoundButton
import ru.spiritus.android.ui.call.callRowScroll

/** #598: ряд кнопок экрана звонка на 360dp — 6 видимых кнопок помещаются, остальные прокручиваются. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h740dp-xxhdpi")
class CallRowSnapshotTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    private fun build(): Pair<HorizontalScrollView, LinearLayout> {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER }
        val icons = listOf(R.drawable.ic_mic, R.drawable.ic_videocam, R.drawable.ic_cameraswitch,
            R.drawable.ic_call_end, R.drawable.ic_volume, R.drawable.ic_hearing)
        icons.forEach { callRoundButton(ctx, row, it, "b") {} }
        return callRowScroll(ctx, row) to row
    }

    @Test fun rowFitsOrScrolls() {
        val (scroll, row) = build()
        val density = ctx.resources.displayMetrics.density
        val w = (360 * density).toInt()
        scroll.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        scroll.layout(0, 0, scroll.measuredWidth, scroll.measuredHeight)
        assertEquals(6, row.childCount)
        assertTrue("ряд обёрнут в HorizontalScrollView", row.parent is HorizontalScrollView)
        val kids = (0 until row.childCount).sumOf { row.getChildAt(it).width }
        assertTrue("кнопки ($kids px) не шире экрана ($w px)", kids <= w)
    }

    @Test fun snapshot360() {
        Snapshots.requireEnabled()
        Snapshots.theme(true)
        val (scroll, _) = build()
        Snapshots.save("call_row_360", scroll, 360)
    }
}
