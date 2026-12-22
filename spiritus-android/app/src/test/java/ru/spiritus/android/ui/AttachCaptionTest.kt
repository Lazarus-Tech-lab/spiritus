package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #74: перенос текста инпута в подпись вложения и очистка инпута только при успехе. */
class AttachCaptionTest {

    @Test
    fun captionFromInputKeepsTextAsIs() {
        assertEquals("Привет", previewCaptionFromInput("Привет"))
    }

    @Test
    fun captionFromInputKeepsEmpty() {
        assertEquals("", previewCaptionFromInput(""))
    }

    @Test
    fun captionFromInputDoesNotTrim() {
        val text = "  строка 1\nстрока 2  \n"
        assertEquals(text, previewCaptionFromInput(text))
    }

    @Test
    fun inputClearedOnlyOnSuccess() {
        assertTrue(shouldClearInputAfterAttachSend(true))
        assertFalse(shouldClearInputAfterAttachSend(false))
    }
}
