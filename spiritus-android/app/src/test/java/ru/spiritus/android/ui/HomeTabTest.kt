package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #525: миграция сохранённой вкладки и условие догрузки истории звонков. */
class HomeTabTest {
    @Test fun legacyNumbersMigrate() {
        // Раньше: 1 = «Профиль», 2 = «Настройки».
        assertEquals(HomeTab.PROFILE, HomeTab.fromKeys(listOf("TAB:1")))
        assertEquals(HomeTab.SETTINGS, HomeTab.fromKeys(listOf("TAB:2")))
        assertEquals(HomeTab.CHATS, HomeTab.fromKeys(listOf("TAB:0")))
    }

    @Test fun namesRoundTrip() {
        HomeTab.entries.forEach { t -> assertEquals(t, HomeTab.fromKeys(listOf(HomeTab.encode(t.index)))) }
        assertEquals("TAB:CALLS", HomeTab.encode(1))
    }

    @Test fun garbageAndMissingFallToChats() {
        assertEquals(HomeTab.CHATS, HomeTab.fromKeys(emptyList()))
        assertEquals(HomeTab.CHATS, HomeTab.fromKeys(listOf("TAB:xyz")))
        assertEquals(HomeTab.CHATS, HomeTab.fromKeys(listOf("TAB:9")))
        assertEquals(HomeTab.CHATS, HomeTab.byIndex(42))
    }

    @Test fun lastTabKeyWins() {
        assertEquals(HomeTab.CALLS, HomeTab.fromKeys(listOf("TAB:1", "chat:x", "TAB:CALLS")))
    }

    @Test fun loadMoreWhenScreenNotFilled() {
        // Контент 400 при экране 1000 и есть курсор — догружаем.
        assertTrue(shouldLoadMoreCalls(true, false, false, 0, 1000, 400, 0))
        // Экран заполнен и мы не у низа — нет.
        assertFalse(shouldLoadMoreCalls(true, false, false, 0, 1000, 5000, 300))
        // Нет курсора / идёт загрузка / ошибка — нет.
        assertFalse(shouldLoadMoreCalls(false, false, false, 0, 1000, 400, 0))
        assertFalse(shouldLoadMoreCalls(true, true, false, 0, 1000, 400, 0))
        assertFalse(shouldLoadMoreCalls(true, false, true, 0, 1000, 400, 0))
        // Экран ещё не измерен.
        assertFalse(shouldLoadMoreCalls(true, false, false, 0, 0, 0, 0))
    }
}
