package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Сохранение навигации: ключи экранов и раздела (#41, #70). */
class MainNavTest {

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
            Dest.StickerEditor("sp1"),
            Dest.Attachments("c1"),
            Dest.ChannelComments("c1"),
            Dest.AutoDownload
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

    /** #41, #70: стек и раздел восстанавливаются после пересоздания Activity, корень в стек не пишется. */
    @Test
    fun navRoundTripKeepsStackAndSection() {
        val keys = encodeNav(listOf(Dest.Main, Dest.ThemePicker, Dest.Chat("c1")), 2)
        assertEquals(listOf<Dest>(Dest.ThemePicker, Dest.Chat("c1")) to 2, decodeNav(keys))
    }

    /** #41: пустой или битый список — только корень и раздел 0. */
    @Test
    fun navDecodeFallsBackToMain() {
        assertEquals(emptyList<Dest>() to 0, decodeNav(emptyList()))
        assertEquals(emptyList<Dest>() to 0, decodeNav(listOf("NoSuchScreen", "TAB:x")))
    }
}
