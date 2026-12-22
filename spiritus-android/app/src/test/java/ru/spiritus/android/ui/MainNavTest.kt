package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    /** #41: encode → destFromKey round-trip для каждого варианта Dest. */
    @Test
    fun destEncodeDecodeRoundTrip() {
        val all = listOf(
            Dest.Main,
            Dest.Chat("c1"),
            Dest.Chat("c1", "m42"),
            Dest.SharePicker,
            Dest.ChatInfo("c1"),
            Dest.Comments("c1", "p1", null),
            Dest.Comments("c1", "p1", "текст"),
            Dest.UserProfile("u1"),
            Dest.NewChat,
            Dest.CreateGroup,
            Dest.CreateChannel,
            Dest.Folders,
            Dest.Sessions,
            Dest.Admin,
            Dest.ThemePicker,
            Dest.LanguagePicker,
            Dest.Permissions,
            Dest.ServerManage,
            Dest.SearchInChat("c1"),
            Dest.SearchInChat("c1", "#tag"),
            Dest.ForwardPicker("c1", listOf("m1", "m2")),
            Dest.ForwardPicker("c1", emptyList()),
            Dest.Stickers,
            Dest.GlobalSearch,
            Dest.Notifications,
            Dest.DataStorage,
            Dest.EditProfile,
            Dest.StickerPack("sp1"),
            Dest.StickerEditor("sp1")
        )
        for (dest in all) {
            assertEquals("round-trip для $dest", dest, destFromKey(dest.encode()))
        }
    }

    /** #41: неизвестное имя или неверное число полей — null, без исключения. */
    @Test
    fun destFromKeyInvalidReturnsNull() {
        assertNull(destFromKey(""))
        assertNull(destFromKey("NoSuchScreen"))
        assertNull(destFromKey("Chatc1")) // нет разделителя — одно поле вместо трёх
        assertNull(destFromKey("ChatInfoab")) // лишних полей
    }

    /** #41: Saver восстанавливает стек и вкладку после пересоздания Activity. */
    @Test
    fun navStateSaverRestoresStackAndTab() {
        val nav = MainNavState()
        nav.push(Dest.Chat("c1"))
        nav.selectTab(2)
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        val saved = with(scope) { MainNavStateSaver.run { save(nav) } }
        val restored = MainNavStateSaver.restore(saved)
        assertEquals(listOf<Dest>(Dest.Main, Dest.Chat("c1")), restored.backstack)
        assertEquals(2, restored.tab)
    }

    /** #41: пустой/битый сохранённый список — fallback на [Dest.Main] и вкладку 0. */
    @Test
    fun navStateSaverEmptyFallsBackToMain() {
        val restored = MainNavStateSaver.restore(emptyList())
        assertEquals(listOf<Dest>(Dest.Main), restored.backstack)
        assertEquals(0, restored.tab)
    }
}
