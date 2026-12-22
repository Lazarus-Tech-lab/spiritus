package ru.spiritus.android.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.ui.chats.stripPreviewEmoji

/** #263: эмодзи-префикс превью убирается, когда в ленте рисуется векторная иконка. */
class PreviewEmojiTest {
    @Test fun stripsEmojiPrefix() {
        assertEquals("Голосовое сообщение 0:12", stripPreviewEmoji("🎤 Голосовое сообщение 0:12"))
        assertEquals("Видеосообщение", stripPreviewEmoji("📹 Видеосообщение"))
        assertEquals("Фото", stripPreviewEmoji("🖼 Фото"))
        assertEquals("отчёт.pdf", stripPreviewEmoji("📎 отчёт.pdf"))
    }

    @Test fun keepsPlainText() {
        assertEquals("Стикер", stripPreviewEmoji("Стикер"))
        assertEquals("Вы: привет", stripPreviewEmoji("Вы: привет"))
        assertEquals("ok go", stripPreviewEmoji("ok go"))
    }
}
