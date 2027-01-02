package ru.spiritus.android.ui


import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #41: стек навигации сохраняется ключами [Dest.encode] (оболочка на View, #253). */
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
            Dest.Contacts,
            Dest.CreateGroup,
            Dest.CreateChannel,
            Dest.Folders,
            Dest.Sessions,
            Dest.ChangePassword,
            Dest.Accounts,
            Dest.Admin,
            Dest.ThemePicker,
            Dest.LanguagePicker,
            Dest.Permissions,
            Dest.NowPlayingApps,
            Dest.ServerManage,
            Dest.SearchInChat("c1"),
            Dest.SearchInChat("c1", "#tag"),
            Dest.ForwardPicker("c1", listOf("m1", "m2")),
            Dest.ForwardPicker("c1", emptyList()),
            Dest.InlinePicker("gif_bot", "cats"),
            Dest.InlinePicker("gif_bot", ""),
            Dest.ContactShare("u1"),
            Dest.Stickers,
            Dest.GlobalSearch,
            Dest.Notifications,
            Dest.DataStorage,
            Dest.EditProfile,
            Dest.StickerPack("sp1"),
            Dest.StickerEditor("sp1"), Dest.StickerEditor("sp1", "st1"),
            Dest.AutoDownload,
            Dest.ReactionSettings,
            Dest.ChannelComments("c1"),
            Dest.ChatBackground(null),
            Dest.ChatBackground("c1"),
            Dest.ChatBackground("c1", forAll = true),
            Dest.AvatarPrivacy,
            Dest.CallsPrivacy,
            Dest.CreatePoll("c1"),
            Dest.InviteLinks("c1"),
            Dest.Call,
            Dest.Calls,
            Dest.CallSettings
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
}
