package ru.spiritus.android.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

/** #678: окно перечитывания по chat.read покрывает загруженные посты, но не выше лимита сервера. */
class ReadRefreshLimitTest {
    @Test fun minimumIsPage() = assertEquals(50, readRefreshLimit(10))
    @Test fun coversLoaded() = assertEquals(80, readRefreshLimit(80))
    @Test fun cappedByServer() = assertEquals(100, readRefreshLimit(400))
}
