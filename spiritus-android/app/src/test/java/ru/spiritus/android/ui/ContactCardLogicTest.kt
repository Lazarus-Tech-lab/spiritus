package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.ContactInfo

/** #586: кнопки карточки-контакта. */
class ContactCardLogicTest {
    private fun info(inContacts: Boolean) = ContactInfo("c1", "carol", "Кэрол", null, null, inContacts)

    @Test fun strangerGetsWriteAndAdd() {
        val m = contactCardModel(info(false), "me")
        assertTrue(m.showWrite); assertTrue(m.showAdd)
        assertEquals("@carol", m.username)
    }

    @Test fun existingContactHasNoAdd() {
        val m = contactCardModel(info(true), "me")
        assertTrue(m.showWrite); assertFalse(m.showAdd)
    }

    @Test fun selfHasNoButtons() {
        val m = contactCardModel(info(false), "c1")
        assertFalse(m.showWrite); assertFalse(m.showAdd)
    }
}
