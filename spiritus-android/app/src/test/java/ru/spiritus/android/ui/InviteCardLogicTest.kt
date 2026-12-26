package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.R
import ru.spiritus.android.data.InviteInfo

/** #572: карточка-приглашение — кнопки только адресату с PENDING, остальные состояния — подписью. */
class InviteCardLogicTest {
    private fun info(type: String = "CHANNEL", status: String = "PENDING", role: String = "SUBSCRIBER") =
        InviteInfo(chatId = "c", chatType = type, title = "news", role = role, status = status, inviteeId = "bob")

    @Test fun inviteeSeesSubscribeAndDeclineForChannel() {
        val m = inviteCardModel(info(), "bob")
        assertTrue(m.showActions)
        assertEquals(R.string.invite_action_subscribe, m.acceptLabel)
        assertNull(m.statusLabel)
        assertEquals(R.string.invite_type_channel, m.typeLabel)
    }

    @Test fun inviteeSeesJoinForGroup() {
        val m = inviteCardModel(info(type = "GROUP", role = "MEMBER"), "bob")
        assertEquals(R.string.invite_action_join, m.acceptLabel)
        assertEquals(R.string.invite_type_group, m.typeLabel)
        assertFalse(m.asAdmin)
    }

    @Test fun senderHasNoButtons() {
        val m = inviteCardModel(info(), "alice")
        assertFalse(m.showActions)
        assertNull(m.acceptLabel)
        assertEquals(R.string.invite_status_waiting, m.statusLabel)
    }

    @Test fun finalStates() {
        assertEquals(R.string.invite_status_subscribed, inviteCardModel(info(status = "ACCEPTED"), "bob").statusLabel)
        assertEquals(R.string.invite_status_joined, inviteCardModel(info(type = "GROUP", status = "ACCEPTED"), "bob").statusLabel)
        assertEquals(R.string.invite_status_accepted, inviteCardModel(info(status = "ACCEPTED"), "alice").statusLabel)
        assertEquals(R.string.invite_status_declined, inviteCardModel(info(status = "DECLINED"), "bob").statusLabel)
        assertEquals(R.string.invite_status_expired, inviteCardModel(info(status = "EXPIRED"), "bob").statusLabel)
        assertFalse(inviteCardModel(info(status = "EXPIRED"), "bob").showActions)
        assertFalse(inviteCardModel(info(status = "DECLINED"), "bob").showActions)
    }

    @Test fun unknownStatusIsPendingAndAdminRoleMarked() {
        assertEquals(InviteCardState.PENDING, inviteCardState(null))
        assertEquals(InviteCardState.DECLINED, inviteCardState("REJECTED"))
        assertTrue(inviteCardModel(info(role = "ADMIN"), "bob").asAdmin)
    }
}
