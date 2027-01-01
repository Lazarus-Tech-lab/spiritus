package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.UpdateNotes

class UpdateNotesTest {
    @Test fun noNotes() {
        assertNull(UpdateNotes.message("Что нового", null))
        assertNull(UpdateNotes.message("Что нового", "  \n"))
    }

    @Test fun headerAndText() {
        assertEquals("Что нового\n\nВерсия 1.2.0\nА", UpdateNotes.message("Что нового", "Версия 1.2.0\nА\n"))
    }

    @Test fun versionValidation() {
        assertTrue(UpdateNotes.canRequest("1.38.77", "1.38.78"))
        assertFalse(UpdateNotes.canRequest("1.38.77-debug", "1.38.78"))
    }
}
