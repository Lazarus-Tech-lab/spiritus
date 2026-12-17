package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** #70: возврат из подраздела настроек на вкладку «Настройки», а не на список чатов. */
class MainNavTest {

    @Test
    fun backFromSubsectionKeepsSettingsTab() {
        val nav = MainNavState()
        nav.selectTab(3)
        nav.push(Dest.ThemePicker)
        assertEquals(BackResult.POPPED, nav.handleBack())
        assertEquals(3, nav.tab)
        assertEquals(Dest.Main, nav.current)
    }

    @Test
    fun backFromEditProfileKeepsProfileTab() {
        val nav = MainNavState()
        nav.selectTab(2)
        nav.push(Dest.EditProfile)
        assertEquals(BackResult.POPPED, nav.handleBack())
        assertEquals(2, nav.tab)
        assertEquals(Dest.Main, nav.current)
    }

    @Test
    fun backOnRootResetsTabThenBackgrounds() {
        val nav = MainNavState()
        nav.selectTab(3)
        assertEquals(BackResult.TAB_RESET, nav.handleBack())
        assertEquals(0, nav.tab)
        assertEquals(BackResult.AT_ROOT, nav.handleBack())
    }

    @Test
    fun replaceRootResetsStack() {
        val nav = MainNavState()
        nav.push(Dest.ThemePicker)
        nav.replaceRoot(Dest.Chat("x"))
        assertEquals(listOf<Dest>(Dest.Main, Dest.Chat("x")), nav.backstack)
        assertEquals(0, nav.tab)
    }
}
