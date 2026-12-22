package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #69: FLAG_SECURE только для SECRET-чата. */
class SecureChatTest {

    @Test
    fun secretChatRequiresSecureFlag() {
        assertTrue(requiresSecureFlag("SECRET"))
    }

    @Test
    fun otherChatTypesDoNotRequireSecureFlag() {
        assertFalse(requiresSecureFlag("DIRECT"))
        assertFalse(requiresSecureFlag("GROUP"))
        assertFalse(requiresSecureFlag("CHANNEL"))
        assertFalse(requiresSecureFlag(null))
        assertFalse(requiresSecureFlag(""))
        assertFalse(requiresSecureFlag("secret"))
    }
}
