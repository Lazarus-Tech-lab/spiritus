package ru.spiritus.android.ui.chat

import android.app.Application
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.MainScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import android.widget.FrameLayout
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ReplyPreview

/** #601: на планшете пузыри не шире ленты и пересчитываются при смене её ширины. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "sw800dp-w1280dp-h800dp")
class TabletBubbleWidthTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val env by lazy { BubbleEnv(null, MainScope(), {}, {}, {}) }
    private val noop = object : MessageActions {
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
    }

    private fun msg(id: String, own: Boolean) = MessageResponse(
        id = id, chatId = "c", senderId = if (own) "me" else "anna",
        body = "Длинное сообщение для проверки ширины пузыря на планшете, которое переносится на несколько строк",
        createdAt = "2026-12-22T12:41:00Z",
        replyTo = ReplyPreview(id = "r", senderId = "anna", senderDisplayName = "Anna", body = "Цитата достаточно длинная, чтобы занять всю ширину пузыря и проверить ограничение"),
        readCount = if (own) 1 else 0,
    )

    private fun check(listWidth: Int, own: Boolean) {
        val mv = MessageView(ctx, env, noop)
        mv.bind(msg("m1", own), MessageBindState(null, "me", false, false, false, false, listWidth, false))
        mv.measure(View.MeasureSpec.makeMeasureSpec(listWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
        mv.layout(0, 0, mv.measuredWidth, mv.measuredHeight)
        assertEquals(listWidth, mv.width)
        for (i in 0 until mv.childCount) {
            val c = mv.getChildAt(i)
            if (c.visibility == View.GONE) continue
            assertTrue("right ${c.right} > $listWidth", c.right <= mv.width)
            assertTrue("left ${c.left} < 0", c.left >= 0)
        }
    }

    @Test fun bubbleFitsAfterWidthChange() {
        // Ширина панели чата: сначала с двумя панелями, потом без боковой.
        for (w in intArrayOf(620, 940, 1100)) for (own in booleanArrayOf(false, true)) check(w, own)
    }

    @Test fun trackerUsesParentWidthBeforeLayout() {
        val parent = FrameLayout(ctx)
        val list = RecyclerView(ctx).apply { layoutManager = LinearLayoutManager(ctx) }
        // Лента ещё без ширины (0), родитель уже разложен.
        parent.addView(list, FrameLayout.LayoutParams(0, 0))
        parent.layout(0, 0, 700, 500)
        assertEquals(0, list.width)
        assertEquals(700, ListWidthTracker(list).width())
    }

    @Test fun trackerRebindsWhenWidthChangesDuringBind() {
        val tracker = arrayOfNulls<ListWidthTracker>(1)
        val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = 3
            override fun onCreateViewHolder(p: ViewGroup, t: Int) = object : RecyclerView.ViewHolder(View(p.context)) {}
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
                tracker[0]!!.width() // как bindState: перезаписывает ширину привязки новой шириной
                h.itemView.layoutParams = RecyclerView.LayoutParams(-1, 50)
            }
        }
        var changed = 0
        adapter.registerAdapterDataObserver(object : RecyclerView.AdapterDataObserver() {
            override fun onItemRangeChanged(positionStart: Int, itemCount: Int) { changed++ }
        })
        // post() у вью без окна не выполняется — кладём ленту в настоящее окно.
        val act = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val list = RecyclerView(act).apply { layoutManager = LinearLayoutManager(act); this.adapter = adapter }
        act.addContentView(list, FrameLayout.LayoutParams(620, 500))
        tracker[0] = ListWidthTracker(list).also { it.attach() }
        fun layoutAt(w: Int) {
            list.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(500, View.MeasureSpec.EXACTLY))
            list.layout(0, 0, w, 500)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
        }
        layoutAt(620)
        val before = changed
        adapter.notifyDataSetChanged() // строки привязываются прямо в проходе с новой шириной
        layoutAt(940)
        assertTrue("после смены ширины строки должны перепривязаться", changed > before)
    }
}
