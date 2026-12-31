package ru.spiritus.android.ui

import android.app.Application
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.core.parseInlineKeyboard
import ru.spiritus.android.ui.chat.BotButtonsView
import ru.spiritus.android.ui.kit.Palettes
import ru.spiritus.android.ui.kit.Theme

/** #692: индикатор ожидания на кнопке и защита от двойного нажатия. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BotButtonsViewTest {
    private val json = """{"inline_keyboard":[[{"text":"A","callback_data":"a"},{"text":"S","switch_inline_query":"q"}]]}"""
    private val rows get() = parseInlineKeyboard(Json.parseToJsonElement(json))
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()

    @Test fun pendingBlocksSecondPressAndReleases() {
        Theme.update(Palettes.spiritus(false), 1f)
        var presses = 0
        var release: (() -> Unit)? = null
        val v = BotButtonsView(ctx).apply { onPress = { _, done -> presses++; release = done }; bind(rows) }
        val first = (v.getChildAt(0) as android.view.ViewGroup).getChildAt(0) as TextView
        first.performClick(); first.performClick()
        assertEquals(1, presses)
        assertEquals("…", first.text.toString())
        release!!.invoke()
        assertEquals("A", first.text.toString())
        first.performClick()
        assertEquals(2, presses)
    }

    @Test fun inertButtonDoesNothing() {
        Theme.update(Palettes.spiritus(false), 1f)
        var presses = 0
        val v = BotButtonsView(ctx).apply { onPress = { _, _ -> presses++ }; bind(rows) }
        ((v.getChildAt(0) as android.view.ViewGroup).getChildAt(1) as TextView).performClick()
        assertEquals(0, presses)
        assertFalse(rows[0][1].active)
    }

    @Test fun sameRowsKeepViews() {
        Theme.update(Palettes.spiritus(false), 1f)
        val v = BotButtonsView(ctx).apply { bind(rows) }
        val before = v.getChildAt(0)
        v.bind(rows)
        assertEquals(before, v.getChildAt(0))
    }
}
