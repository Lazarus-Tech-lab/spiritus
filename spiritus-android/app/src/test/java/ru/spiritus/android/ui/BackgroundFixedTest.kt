package ru.spiritus.android.ui

import android.app.Activity
import android.graphics.Bitmap
import android.view.View
import android.widget.ImageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.core.ChatBackgroundSpec
import ru.spiritus.android.ui.widgets.BackgroundView

/** #401: фон «по размеру экрана» — при сжатии (клавиатура) картинка держит полную высоту и обрезается. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class BackgroundFixedTest {
    private fun imageHeightAfterShrink(fixed: Boolean): Int {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bg = BackgroundView(activity)
        val spec = ChatBackgroundSpec(type = ChatBackgroundSpec.TYPE_IMAGE, fixed = fixed)
        bg.bindLocalImage(Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888), spec)
        fun layout(h: Int) {
            bg.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            bg.layout(0, 0, 400, h)
        }
        layout(1000)
        layout(600) // открылась клавиатура
        val image = (0 until bg.childCount).map { bg.getChildAt(it) }.first { it is ImageView }
        return image.height
    }

    @Test
    fun fixedKeepsFullHeight() = assertEquals(1000, imageHeightAfterShrink(fixed = true))

    @Test
    fun defaultShrinks() = assertEquals(600, imageHeightAfterShrink(fixed = false))

    @Test
    fun fixedSurvivesJson() {
        val s = ChatBackgroundSpec(type = ChatBackgroundSpec.TYPE_COLOR, fixed = true)
        assertTrue(ChatBackgroundSpec.fromJson(s.toJson())!!.fixed)
        // по умолчанию поле не пишется — старые клиенты и сервер его не видят
        assertFalse(ChatBackgroundSpec().toJson().contains("fixed"))
    }
}
