package ru.spiritus.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.spiritus.android.core.Drafts
import ru.spiritus.android.ui.chats.draftPreview

/** #258: черновики — по серверу и чату, пустой удаляется, счётчик изменений растёт. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DraftsTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun storesPerServerAndChat() {
        Drafts.set(ctx, "s1", "c1", "привет  \n")
        assertEquals("привет", Drafts.get(ctx, "s1", "c1"))
        assertNull(Drafts.get(ctx, "s2", "c1"))
        assertNull(Drafts.get(ctx, "s1", "c2"))
    }

    @Test fun draftPerTopicDoesNotMixWithChat() {
        assertEquals("s1|c1", Drafts.key("s1", "c1"))
        assertEquals("s1|c1|t1", Drafts.key("s1", "c1", "t1"))
        Drafts.set(ctx, "s1", "c9", "общий")
        Drafts.set(ctx, "s1", "c9", "тема1", "t1")
        assertEquals("общий", Drafts.get(ctx, "s1", "c9"))
        assertEquals("тема1", Drafts.get(ctx, "s1", "c9", "t1"))
        assertNull(Drafts.get(ctx, "s1", "c9", "t2"))
        Drafts.clear(ctx, "s1", "c9", "t1")
        assertNull(Drafts.get(ctx, "s1", "c9", "t1"))
        assertEquals("общий", Drafts.get(ctx, "s1", "c9"))
    }

    @Test fun blankRemovesAndBumpsVersion() {
        Drafts.set(ctx, "s1", "c1", "текст")
        val v = Drafts.changes.value
        Drafts.set(ctx, "s1", "c1", "текст")
        assertEquals("одинаковое значение не меняет счётчик", v, Drafts.changes.value)
        Drafts.clear(ctx, "s1", "c1")
        assertNull(Drafts.get(ctx, "s1", "c1"))
        assertNotEquals(v, Drafts.changes.value)
    }

    @Test fun previewStripsStylesAndNewlines() {
        assertEquals("жирный и строка", draftPreview("**жирный** и\n\nстрока  "))
    }
}
