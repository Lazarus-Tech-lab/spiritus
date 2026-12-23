package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** #368: превью (лента, цитата ответа, уведомление) не выдаёт скрытый текст. */
class SpoilerPreviewTest {
    @Test fun spoilerMasked() {
        val p = TextStyles.preview("пароль: ||qwerty123||, не говори")
        assertFalse(p.contains("qwerty"))
        assertEquals("пароль: ░░░░░░, не говори", p)
    }

    @Test fun shortSpoilerKeepsLengthAndStripsOtherStyles() =
        assertEquals("жирный и ░░", TextStyles.preview("**жирный** и ||ок||"))

    @Test fun noSpoilerSameAsStrip() =
        assertEquals(TextStyles.strip("**жирный** текст"), TextStyles.preview("**жирный** текст"))
}
