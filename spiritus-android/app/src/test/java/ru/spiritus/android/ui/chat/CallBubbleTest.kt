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
import ru.spiritus.android.data.CallInfo
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.kit.dp

/** #584: карточка звонка в ленте — заголовок, время/длительность, перезвон по тапу. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class CallBubbleTest {
    private class Actions : MessageActions {
        var callBacks = 0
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
        override fun onCallBack(m: MessageResponse) { callBacks++ }
    }

    private fun bind(info: CallInfo, own: Boolean, actions: Actions = Actions()): Pair<MessageView, Actions> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MessageView(activity, BubbleEnv(null, MainScope(), {}, {}, {}), actions)
        val m = MessageResponse(id = "1", chatId = "c", senderId = if (own) "me" else "anna", createdAt = "2026-12-22T12:41:00Z", call = info)
        view.bind(m, MessageBindState(null, "me", own, true, true, false, 390.dp, false))
        activity.setContentView(FrameLayout(activity).apply { addView(view, FrameLayout.LayoutParams(390.dp, ViewGroup.LayoutParams.WRAP_CONTENT)) })
        return view to actions
    }

    @Test
    fun outgoingCard() {
        val (v, _) = bind(CallInfo("c1", "ENDED", durationSec = 125), own = true)
        assertEquals(View.VISIBLE, v.callCard.visibility)
        assertEquals(v.context.getString(ru.spiritus.android.R.string.call_msg_outgoing), v.callCard.title.text.toString())
        assertTrue(v.callCard.subtitle.text.toString().endsWith("2:05"))
        assertEquals(CallCardKind.OUTGOING, v.callCard.kind)
    }

    @Test
    fun incomingCard() {
        val (v, _) = bind(CallInfo("c1", "ENDED", durationSec = 10), own = false)
        assertEquals(CallCardKind.INCOMING, v.callCard.kind)
    }

    @Test
    fun missedCardIsRedAndNoDuration() {
        val (v, _) = bind(CallInfo("c1", "ENDED", reason = "MISSED"), own = false)
        assertEquals(CallCardKind.MISSED, v.callCard.kind)
        assertTrue(!v.callCard.subtitle.text.contains("·"))
        assertEquals(ru.spiritus.android.ui.kit.Theme.palette.danger, v.callCard.title.currentTextColor)
    }

    @Test
    fun cancelledOwnIsOutgoingButForPeerMissed() {
        assertEquals(CallCardKind.OUTGOING, callCardKind(CallInfo("c", "ENDED", reason = "CANCELLED"), own = true))
        assertEquals(CallCardKind.MISSED, callCardKind(CallInfo("c", "ENDED", reason = "CANCELLED"), own = false))
    }

    @Test
    fun videoCardDoesNotInterceptTouches() {
        val (v, a) = bind(CallInfo("c1", "ENDED", video = true, durationSec = 60), own = true)
        assertEquals(v.context.getString(ru.spiritus.android.R.string.call_msg_video), v.callCard.title.text.toString())
        assertTrue(v.callCard.subtitle.text.toString().endsWith("1:00"))
        // Карточка не перехватывает касания: тап/удержание — у GestureDetector пузыря.
        assertTrue(!v.callCard.isClickable)
        assertEquals(0, a.callBacks)
    }
}
