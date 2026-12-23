package ru.spiritus.android.ui.chat

import android.app.Activity
import android.view.ActionMode
import android.view.Menu
import android.view.MenuInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboMenu
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.ui.kit.dp

/** #324: повторное удержание выбранного сообщения выделяет текст, «Цитировать» отдаёт фрагмент. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class MessageTextSelectionTest {
    private val body = "Привет! Посмотришь новые макеты сегодня вечером?"

    private class Actions(var textSelection: Boolean) : MessageActions {
        var longPresses = 0
        var started: MessageResponse? = null
        var quoted: String? = null
        override fun onTap(m: MessageResponse, anchor: View) {}
        override fun onLongPress(m: MessageResponse, anchor: View) { longPresses++ }
        override fun onDoubleTap(m: MessageResponse) {}
        override fun onReplyClick(messageId: String) {}
        override fun onReact(m: MessageResponse, emoji: String) {}
        override fun onReactionUsers(m: MessageResponse, emoji: String) {}
        override fun onComments(m: MessageResponse) {}
        override fun onOpenUser(userId: String) {}
        override fun onHashtag(tag: String) {}
        override fun onVoicePlay(attId: String) {}
        override fun wantsTextSelection(m: MessageResponse) = textSelection
        override fun onTextSelectionStarted(m: MessageResponse) { started = m }
        override fun canQuote(m: MessageResponse) = true
        override fun onQuoteFragment(m: MessageResponse, fragment: String) { quoted = fragment }
    }

    private fun setup(actions: Actions): Pair<MessageView, TextView> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = MessageView(activity, BubbleEnv(null, MainScope(), {}, {}, {}), actions)
        val m = MessageResponse(id = "1", chatId = "c", senderId = "anna", body = body, createdAt = "2026-12-22T12:41:00Z")
        view.bind(m, MessageBindState(null, "me", false, true, true, false, 390.dp, false))
        activity.setContentView(FrameLayout(activity).apply { addView(view, FrameLayout.LayoutParams(390.dp, ViewGroup.LayoutParams.WRAP_CONTENT)) })
        view.measure(View.MeasureSpec.makeMeasureSpec(390.dp, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view to findText(view)!!
    }

    private fun findText(v: View): TextView? = when {
        v is TextView && v.text.toString() == body -> v
        v is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { findText(v.getChildAt(it)) }
        else -> null
    }

    @Test
    fun secondLongPressSelectsText() {
        val actions = Actions(textSelection = true)
        val (view, tv) = setup(actions)
        val loc = IntArray(2).also { tv.getLocationOnScreen(it) }
        view.longPress(loc[0] + 20f, loc[1] + tv.height / 2f)
        assertTrue(tv.isTextSelectable)
        assertNotNull(actions.started)
        assertEquals(0, actions.longPresses) // выбор сообщений не тронут
        assertNotNull(tv.customSelectionActionModeCallback)
    }

    @Test
    fun firstLongPressKeepsSelectionBehaviour() {
        val actions = Actions(textSelection = false)
        val (view, tv) = setup(actions)
        view.longPress(10f, 10f)
        assertEquals(1, actions.longPresses)
        assertFalse(tv.isTextSelectable)
    }

    @Test
    fun quoteMenuPassesSelectedFragment() {
        val actions = Actions(textSelection = true)
        val (view, tv) = setup(actions)
        view.longPress() // не по тексту — выделяется весь текст
        android.text.Selection.setSelection(tv.text as android.text.Spannable, 0, 7)
        val cb = tv.customSelectionActionModeCallback!!
        val menu = RoboMenu(tv.context)
        val mode = object : ActionMode() {
            override fun setTitle(title: CharSequence?) {}
            override fun setTitle(resId: Int) {}
            override fun setSubtitle(subtitle: CharSequence?) {}
            override fun setSubtitle(resId: Int) {}
            override fun setCustomView(view: View?) {}
            override fun invalidate() {}
            override fun finish() {}
            override fun getMenu(): Menu = menu
            override fun getTitle(): CharSequence? = null
            override fun getSubtitle(): CharSequence? = null
            override fun getCustomView(): View? = null
            override fun getMenuInflater(): MenuInflater = MenuInflater(tv.context)
        }
        assertTrue(cb.onCreateActionMode(mode, menu))
        assertEquals(1, menu.size())
        assertTrue(cb.onActionItemClicked(mode, menu.getItem(0)))
        assertEquals("Привет!", actions.quoted)
    }
}
