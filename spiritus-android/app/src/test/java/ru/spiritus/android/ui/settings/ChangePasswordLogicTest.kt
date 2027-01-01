package ru.spiritus.android.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangePasswordLogicTest {
    @Test fun ok() = assertTrue(ChangePasswordLogic.canSubmit("old", "newpass12", "newpass12"))
    @Test fun emptyCurrent() = assertFalse(ChangePasswordLogic.canSubmit("", "newpass12", "newpass12"))
    @Test fun short() = assertFalse(ChangePasswordLogic.canSubmit("old", "short7!", "short7!"))
    @Test fun tooLong() = assertFalse(ChangePasswordLogic.canSubmit("old", "a".repeat(73), "a".repeat(73)))
    @Test fun max() = assertTrue(ChangePasswordLogic.canSubmit("old", "a".repeat(72), "a".repeat(72)))
    @Test fun mismatch() = assertFalse(ChangePasswordLogic.canSubmit("old", "newpass12", "newpass13"))
    @Test fun sameAsOld() = assertFalse(ChangePasswordLogic.canSubmit("password1", "password1", "password1"))
}
