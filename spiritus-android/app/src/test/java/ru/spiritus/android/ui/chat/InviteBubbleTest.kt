package ru.spiritus.android.ui.chat

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.spiritus.android.R
import ru.spiritus.android.data.InviteInfo
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.kit.dp

/** #572: карточка-приглашение в пузыре — кнопки адресату, подпись статуса, текст body не дублируется. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class InviteBubbleTest {
    private class Actions : MessageActions {
        var accepted = 0
        var declined = 0
        override fun onTap(m: MessageResponse, anchor: View) {}
        override fun onLongPress(m: MessageResponse, anchor: View) {}
        override fun onDoubleTap(m: MessageResponse) {}
        override fun onReplyClick(messageId: String) {}
        override fun onReact(m: MessageResponse, emoji: String) {}
        override fun onReactionUsers(m: MessageResponse, emoji: String) {}
        override fun onComments(m: MessageResponse) {}
        override fun onOpenUser(userId: String) {}
        override fun onHashtag(tag: String) {}
        override fun onVoicePlay(attId: String) {}
        override fun onInviteAccept(m: MessageResponse, invite: InviteInfo, done: () -> Unit) { accepted++ }
        override fun onInviteDecline(m: MessageResponse, invite: InviteInfo, done: () -> Unit) { declined++; done() }
    }

    private fun bind(status: String, self: String, actions: Actions = Actions()): Pair<MessageView, Actions> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MessageView(activity, BubbleEnv(null, MainScope(), {}, {}, {}), actions)
        val m = MessageResponse(id = "1", chatId = "dm", senderId = "alice", body = "news", createdAt = "2026-12-26T12:41:00Z",
            invite = InviteInfo("ch", "CHANNEL", "news", null, "SUBSCRIBER", status, null, "bob"))
        view.bind(m, MessageBindState(null, self, false, false, false, false, 390.dp, false))
        activity.setContentView(FrameLayout(activity).apply { addView(view, FrameLayout.LayoutParams(390.dp, ViewGroup.LayoutParams.WRAP_CONTENT)) })
        return view to actions
    }

    @Test
    fun inviteeGetsButtons() {
        val (v, a) = bind("PENDING", "bob")
        assertEquals(View.VISIBLE, v.inviteCard.visibility)
        assertEquals("news", v.inviteCard.title.text.toString())
        assertEquals(v.context.getString(R.string.invite_action_subscribe), v.inviteCard.accept.text.toString())
        assertEquals(View.GONE, v.inviteCard.status.visibility)
        v.inviteCard.accept.performClick()
        assertEquals(1, a.accepted)
        // пока запрос идёт — кнопки заблокированы, второй клик не уходит
        assertTrue(!v.inviteCard.accept.isEnabled)
        v.inviteCard.decline.performClick()
        assertEquals(0, a.declined)
    }

    @Test
    fun declineUnlocksAfterDone() {
        val (v, a) = bind("PENDING", "bob")
        v.inviteCard.decline.performClick()
        assertEquals(1, a.declined)
        assertTrue(v.inviteCard.accept.isEnabled)
    }

    @Test
    fun senderSeesStatusOnly() {
        val (v, _) = bind("PENDING", "alice")
        assertEquals(View.VISIBLE, v.inviteCard.status.visibility)
        assertEquals(v.context.getString(R.string.invite_status_waiting), v.inviteCard.status.text.toString())
    }

    @Test
    fun expiredHasNoButtons() {
        val (v, _) = bind("EXPIRED", "bob")
        assertEquals(v.context.getString(R.string.invite_status_expired), v.inviteCard.status.text.toString())
        assertTrue(v.inviteCard.model?.showActions == false)
    }
}
