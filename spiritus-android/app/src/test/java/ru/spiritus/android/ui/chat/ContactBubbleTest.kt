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
import ru.spiritus.android.data.ContactInfo
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.kit.dp

/** #586: карточка контакта в пузыре. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class ContactBubbleTest {
    private class Actions : MessageActions {
        var written = 0
        var added = 0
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
        override fun onContactWrite(m: MessageResponse, contact: ContactInfo) { written++ }
        override fun onContactAdd(m: MessageResponse, contact: ContactInfo, done: () -> Unit) { added++ }
    }

    private fun bind(inContacts: Boolean, self: String): Pair<MessageView, Actions> {
        val actions = Actions()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MessageView(activity, BubbleEnv(null, MainScope(), {}, {}, {}), actions)
        val m = MessageResponse(id = "1", chatId = "dm", senderId = "alice", body = "@carol", createdAt = "2026-12-26T12:41:00Z",
            contact = ContactInfo("carol-id", "carol", "Кэрол", null, null, inContacts))
        view.bind(m, MessageBindState(null, self, false, false, false, false, 390.dp, false))
        activity.setContentView(FrameLayout(activity).apply { addView(view, FrameLayout.LayoutParams(390.dp, ViewGroup.LayoutParams.WRAP_CONTENT)) })
        return view to actions
    }

    @Test
    fun strangerGetsWriteAndAdd() {
        val (v, a) = bind(false, "bob")
        assertEquals(View.VISIBLE, v.contactCard.visibility)
        assertEquals("Кэрол", v.contactCard.name.text.toString())
        assertEquals("@carol", v.contactCard.username.text.toString())
        assertEquals(v.context.getString(R.string.contact_card_write), v.contactCard.write.text.toString())
        assertEquals(View.VISIBLE, v.contactCard.add.visibility)
        v.contactCard.write.performClick()
        v.contactCard.add.performClick()
        assertEquals(1, a.written)
        assertEquals(1, a.added)
        assertTrue(!v.contactCard.add.isEnabled) // пока запрос идёт
    }

    @Test
    fun selfCardTapDoesNotWrite() {
        val (v, a) = bind(false, "carol-id")
        val loc = IntArray(2)
        v.contactCard.getLocationOnScreen(loc)
        val t = android.os.SystemClock.uptimeMillis()
        v.bubble.let {
            it.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, loc[0] + 5f, loc[1] + 5f, 0))
            it.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 20, android.view.MotionEvent.ACTION_UP, loc[0] + 5f, loc[1] + 5f, 0))
        }
        org.robolectric.shadows.ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        assertEquals(0, a.written)
    }

    @Test
    fun existingContactHasNoAdd() {
        val (v, _) = bind(true, "bob")
        assertEquals(View.GONE, v.contactCard.add.visibility)
    }

    @Test
    fun selfCardHasNoButtons() {
        val (v, _) = bind(false, "carol-id")
        assertEquals(View.GONE, v.contactCard.add.visibility)
        assertTrue(v.contactCard.model?.showWrite == false)
    }
}
