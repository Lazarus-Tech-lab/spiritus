package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeBackTest {
    @Test fun farEnoughCompletes() = assertTrue(shouldCompleteSwipeBack(400f, 1000f, 0f))
    @Test fun shortSlowReturns() = assertFalse(shouldCompleteSwipeBack(200f, 1000f, 300f))
    @Test fun fastFlingCompletes() = assertTrue(shouldCompleteSwipeBack(120f, 1000f, 2000f))
    @Test fun tinyFlingIgnored() = assertFalse(shouldCompleteSwipeBack(20f, 1000f, 3000f))
}
