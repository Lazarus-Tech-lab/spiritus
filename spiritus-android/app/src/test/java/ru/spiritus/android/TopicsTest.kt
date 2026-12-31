package ru.spiritus.android

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.SendMessageRequest
import ru.spiritus.android.data.TopicResponse
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.canManageTopic
import ru.spiritus.android.ui.canPostInTopic
import ru.spiritus.android.ui.destFromKey
import ru.spiritus.android.ui.encode
import ru.spiritus.android.ui.filterForTopic
import ru.spiritus.android.ui.topicMatches
import ru.spiritus.android.ui.withIncoming
import ru.spiritus.android.ui.withUpdated

/** #577: темы форума — DTO, кодек Dest, права и фильтр ленты. */
class TopicsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }

    private fun msg(id: String, topic: String?) =
        MessageResponse(id = id, chatId = "c", senderId = "u", createdAt = "2026-01-01T00:00:00Z", topicId = topic)

    @Test fun incomingEventsRespectTopic() {
        val a = msg("a", "t1")
        val b = msg("b", "t2")
        val g = msg("g", null)
        // тема t1: чужие и General не попадают, дубликат игнорируется
        var feed = emptyList<MessageResponse>()
        for (m in listOf(a, b, g, a)) feed = feed.withIncoming(m, "t1", false)
        assertEquals(listOf("a"), feed.map { it.id })
        // General: только без темы
        feed = emptyList()
        for (m in listOf(a, b, g)) feed = feed.withIncoming(m, "gen", true)
        assertEquals(listOf("g"), feed.map { it.id })
        // обновление чужого сообщения ленту не меняет
        val edited = b.copy(body = "x")
        assertEquals(listOf(a), listOf(a).withUpdated(edited, "t1", false))
        assertEquals("x", listOf(b).withUpdated(edited, "t2", false).single().body)
    }

    @Test fun topicMutedLogicAndMenu() {
        val now = java.time.Instant.parse("2026-12-26T00:00:00Z")
        assertFalse(ru.spiritus.android.ui.isTopicMuted(null, now))
        assertFalse(ru.spiritus.android.ui.isTopicMuted("2026-12-25T00:00:00Z", now))
        assertFalse(ru.spiritus.android.ui.isTopicMuted("мусор", now))
        assertTrue(ru.spiritus.android.ui.isTopicMuted("2027-01-01T00:00:00Z", now))
        assertEquals(listOf("mute"), ru.spiritus.android.ui.topicMenuActions(false))
        assertEquals("mute", ru.spiritus.android.ui.topicMenuActions(true).first())
        assertEquals(4, ru.spiritus.android.ui.topicMenuActions(true).size)
        assertEquals("2027-01-01T00:00:00Z", json.decodeFromString<TopicResponse>("""{"id":"t","title":"a","mutedUntil":"2027-01-01T00:00:00Z"}""").mutedUntil)
    }

    @Test fun parsesTopicAndForumFlag() {
        val t = json.decodeFromString<TopicResponse>("""{"id":"t1","title":"Общее","general":true,"closed":false,"unreadCount":3,"extra":1}""")
        assertTrue(t.general); assertEquals(3, t.unreadCount)
        val c = json.decodeFromString<ChatResponse>("""{"id":"c","type":"GROUP","forum":true}""")
        assertTrue(c.forum)
        assertFalse(json.decodeFromString<ChatResponse>("""{"id":"c","type":"GROUP"}""").forum)
        assertEquals("t9", json.decodeFromString<MessageResponse>("""{"id":"m","chatId":"c","senderId":"u","createdAt":"x","topicId":"t9"}""").topicId)
    }

    @Test fun topicIdInRequestOnlyWhenSet() {
        assertTrue(json.encodeToString(SendMessageRequest(body = "x", topicId = "t1")).contains("\"topicId\":\"t1\""))
        assertFalse(json.encodeToString(SendMessageRequest(body = "x")).contains("topicId"))
    }

    @Test fun destCodec() {
        assertEquals(Dest.Topics("c1"), destFromKey(Dest.Topics("c1").encode()))
        val withTopic = Dest.Chat("c1", null, "t1")
        assertEquals(withTopic, destFromKey(withTopic.encode()))
        assertEquals(Dest.Chat("c1", "m1", "t1"), destFromKey(Dest.Chat("c1", "m1", "t1").encode()))
        // старый ключ из 3 частей и без темы
        assertEquals(Dest.Chat("c1", "m1"), destFromKey("Chat\u001Fc1\u001Fm1"))
        assertEquals(Dest.Chat("c1"), destFromKey(Dest.Chat("c1").encode()))
        assertNull(destFromKey("Topics"))
    }

    @Test fun timelineFilter() {
        val all = listOf(msg("a", null), msg("b", "t1"), msg("c", "t2"))
        assertEquals(listOf("a", "b", "c"), all.filterForTopic(null, false).map { it.id })
        assertEquals(listOf("a"), all.filterForTopic("gen", true).map { it.id })
        assertEquals(listOf("b"), all.filterForTopic("t1", false).map { it.id })
        assertTrue(topicMatches("t1", false, "t1"))
        assertFalse(topicMatches("t1", false, null))
    }

    @Test fun perms() {
        assertTrue(canManageTopic("OWNER", "x", "me", false))
        assertTrue(canManageTopic("ADMIN", "x", "me", false))
        assertTrue(canManageTopic("MEMBER", "me", "me", false))
        assertFalse(canManageTopic("MEMBER", "x", "me", false))
        assertFalse(canManageTopic("OWNER", "me", "me", true))
        assertFalse(canManageTopic("MEMBER", null, null, false))
        assertTrue(canPostInTopic("MEMBER", "x", "me", false, closed = false))
        assertFalse(canPostInTopic("MEMBER", "x", "me", false, closed = true))
        assertTrue(canPostInTopic("MEMBER", "me", "me", false, closed = true))
        assertTrue(canPostInTopic("ADMIN", "x", "me", false, closed = true))
    }
}
