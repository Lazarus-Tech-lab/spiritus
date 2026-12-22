package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.spiritus.android.data.MessageResponse

/**
 * #100: повторный loadInitial (SSE-событие/возврат в чат) не должен обнулять
 * уже пролистанные вверх старые страницы ленты — свежая страница вливается в неё.
 */
class TimelineMergeTest {

    private fun msg(id: String, body: String? = null, createdAt: String = "2026-12-18T10:00:00Z") =
        MessageResponse(id = id, chatId = "c1", senderId = "u1", body = body, createdAt = createdAt)

    @Test
    fun emptyTimelineTakesPageAsIs() {
        val page = listOf(msg("m3"), msg("m4"))
        assertEquals(page, mergeTimeline(emptyList(), page))
    }

    @Test
    fun reloadKeepsScrolledOlderPages() {
        // Пользователь пролистал вверх: старые страницы уже в ленте.
        val existing = listOf(msg("m1"), msg("m2"), msg("m3"), msg("m4"))
        // Повторная загрузка приносит только первую (свежую) страницу.
        val fresh = listOf(msg("m3"), msg("m4", body = "изменено"), msg("m5"))

        val merged = mergeTimeline(existing, fresh)

        assertEquals(listOf("m1", "m2", "m3", "m4", "m5"), merged.map { it.id })
        // Известное сообщение обновилось (правка/галочки), старые страницы не тронуты.
        assertEquals("изменено", merged.first { it.id == "m4" }.body)
    }

    @Test
    fun noDuplicatesWhenFreshOverlapsExisting() {
        val existing = listOf(msg("m1"), msg("m2"))
        val fresh = listOf(msg("m1"), msg("m2"), msg("m3"))

        val merged = mergeTimeline(existing, fresh)

        assertEquals(listOf("m1", "m2", "m3"), merged.map { it.id })
        assertEquals(merged.map { it.id }.distinct().size, merged.size)
    }

    @Test
    fun newMessagesAppendInOrder() {
        val existing = listOf(msg("m1"))
        val fresh = listOf(msg("m1"), msg("m2"), msg("m3"))

        assertEquals(listOf("m1", "m2", "m3"), mergeTimeline(existing, fresh).map { it.id })
    }
}
