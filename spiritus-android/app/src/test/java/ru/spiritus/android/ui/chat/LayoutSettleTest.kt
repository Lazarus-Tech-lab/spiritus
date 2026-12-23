package ru.spiritus.android.ui.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #403: меню сообщения открывается, только когда клавиатура скрыта и лента перестала менять высоту. */
class LayoutSettleTest {
    @Test
    fun waitsWhileKeyboardAnimatesOut() {
        val s = LayoutSettle()
        // флаг клавиатуры уже погас, но лента ещё растёт — ждать
        assertFalse(s.check(keyboardShown = true, listHeight = 1000, stepMs = 32))
        assertFalse(s.check(false, 1100, 32))
        assertFalse(s.check(false, 1300, 32))
        assertFalse(s.check(false, 1500, 32))
        // высота стоит три проверки подряд — готово
        assertFalse(s.check(false, 1600, 32))
        assertFalse(s.check(false, 1600, 32))
        assertFalse(s.check(false, 1600, 32))
        assertTrue(s.check(false, 1600, 32))
    }

    @Test
    fun givesUpAfterMaxWait() {
        val s = LayoutSettle(maxWaitMs = 100)
        assertFalse(s.check(true, 1000, 40))
        assertFalse(s.check(true, 1000, 40))
        assertTrue(s.check(true, 1000, 40))
    }

    @Test
    fun neededOnlyWhenKeyboardOrShrunk() {
        assertTrue(LayoutSettle.needed(keyboardShown = true, listHeight = 1600, fullListHeight = 1600, slackPx = 50))
        assertTrue(LayoutSettle.needed(false, 1200, 1600, 50))   // лента ещё не вернулась к полной высоте
        assertFalse(LayoutSettle.needed(false, 1580, 1600, 50))  // плашка ответа — в пределах допуска
        assertFalse(LayoutSettle.needed(false, 1600, 1600, 50))
    }
}
