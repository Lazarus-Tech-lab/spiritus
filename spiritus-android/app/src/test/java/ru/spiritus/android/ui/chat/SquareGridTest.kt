package ru.spiritus.android.ui.chat

import android.app.Application
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #355: медиа в профиле — 3 колонки по фактической ширине. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SquareGridTest {
    @Test fun threeColumnsByActualWidth() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val grid = SquareGrid(ctx, columns = 3, gap = 4)
        repeat(7) { grid.addView(View(ctx)) }
        grid.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        grid.layout(0, 0, 400, grid.measuredHeight)
        val cell = (400 - 8) / 3
        assertEquals(cell, grid.getChildAt(0).width)
        assertEquals(2 * (cell + 4), grid.getChildAt(2).left) // третья — в первом ряду
        assertEquals(cell + 4, grid.getChildAt(3).top)        // четвёртая — второй ряд
        assertEquals(3 * cell + 2 * 4, grid.measuredHeight)   // 7 ячеек → 3 ряда
    }
}
