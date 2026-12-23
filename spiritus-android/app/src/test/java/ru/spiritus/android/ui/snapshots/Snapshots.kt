package ru.spiritus.android.ui.snapshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import org.junit.Assume.assumeTrue
import ru.spiritus.android.ui.kit.Palettes
import ru.spiritus.android.ui.kit.Theme
import java.io.File

/**
 * Снимки UI на View в JVM (Robolectric, нативная графика) — для проверки вёрстки без устройства (#253).
 * Тесты запускаются только с `-Psnapshots=1`, PNG — в `app/build/snapshots/`.
 */
object Snapshots {
    fun requireEnabled() = assumeTrue("снимки выключены (-Psnapshots=1)", !System.getProperty("snapshots").isNullOrBlank())

    fun theme(dark: Boolean) = Theme.update(Palettes.spiritus(dark), 1f)

    /** Отрисовать [view] шириной [widthDp] (высота — по содержимому или [heightDp]) и сохранить. */
    fun save(name: String, view: View, widthDp: Int, heightDp: Int = 0, background: Int = Theme.palette.bg) {
        val density = view.resources.displayMetrics.density
        val w = (widthDp * density).toInt()
        if (view.layoutParams == null) view.layoutParams = ViewGroup.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        val hSpec = if (heightDp > 0) View.MeasureSpec.makeMeasureSpec((heightDp * density).toInt(), View.MeasureSpec.EXACTLY)
        else View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), hSpec)
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val bmp = Bitmap.createBitmap(view.measuredWidth.coerceAtLeast(1), view.measuredHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(background)
        view.draw(c)
        val dir = File(System.getProperty("snapshotsDir") ?: "build/snapshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
