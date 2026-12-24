package ru.spiritus.android

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.AuthResponse
import ru.spiritus.android.data.ChatEventPayload
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.NotificationPayload
import ru.spiritus.android.data.UpdateProfileRequest

class DtoSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    @Test
    fun parsesAuthResponse() {
        val raw = """{"id":"u1","username":"alice","displayName":"Alice","accessToken":"tok","tokenType":"Bearer","expiresIn":900}"""
        val auth = json.decodeFromString<AuthResponse>(raw)
        assertEquals("alice", auth.username)
        assertEquals("tok", auth.accessToken)
    }

    @Test
    fun parsesChatResponseWithUnknownFields() {
        val raw = """{"id":"c1","type":"DIRECT","title":null,"allowComments":false,
          "participants":[{"userId":"u2","username":"bob","displayName":"Bob","avatarUrl":"/api/public/avatars/u2","online":true,"role":"MEMBER"}],
          "lastMessage":null,"unreadCount":3,"role":"OWNER","chatFolderId":null,"futureField":42}"""
        val chat = json.decodeFromString<ChatResponse>(raw)
        assertEquals("Bob", chat.displayTitle("u1"))
        assertEquals("OWNER", chat.role)
    }

    @Test
    fun parsesNotificationPayload() {
        val raw = """{"id":"n1","recipientId":"u1","chatId":"c1","messageId":"m1","type":"message.created","isRead":false,"createdAt":"2026-01-01T00:00:00Z"}"""
        val payload = json.decodeFromString<NotificationPayload>(raw)
        assertEquals("c1", payload.chatId)
    }

    @Test
    fun profilePatchOmitsNullDisplayNameButKeepsEmptyStatus() {
        // statusText="" clears the status server-side; displayName=null means "unchanged".
        val encoded = json.encodeToString(
            UpdateProfileRequest.serializer(),
            UpdateProfileRequest(displayName = null, statusText = "")
        )
        assertTrue(encoded.contains("\"statusText\":\"\""))
        assertTrue(!encoded.contains("displayName"))
    }

    @Test
    fun chatEventFromServer() {
        // Формат ChatEvent бэкенда (#4): Instant в ISO, messageId может отсутствовать.
        val e = json.decodeFromString<ChatEventPayload>(
            """{"type":"chat.read","chatId":"c1","actorId":"u1","messageId":null,"at":"2026-12-15T10:00:00Z","extra":1}"""
        )
        assertEquals(ChatEventPayload.CHAT_READ, e.type)
        assertEquals("u1", e.actorId)
        assertEquals(null, e.messageId)
        assertTrue(e.type in ChatEventPayload.ALL)
    }

    @Test
    fun deviceSyncEventsFromServer() {
        // #48: message.created/chat.updated — с chatId; user.updated — chatId=null, actorId — пользователь.
        // Старый сервер их не шлёт вовсе; SseClient маршрутизирует по имени события в ChatEventPayload.ALL.
        val created = json.decodeFromString<ChatEventPayload>(
            """{"type":"message.created","chatId":"c1","actorId":"u1","messageId":"m9","at":"2026-12-15T10:00:00Z"}"""
        )
        assertEquals(ChatEventPayload.MESSAGE_CREATED, created.type)
        assertEquals("c1", created.chatId)
        assertEquals("m9", created.messageId)
        assertTrue(created.type in ChatEventPayload.ALL)

        val chatUpdated = json.decodeFromString<ChatEventPayload>(
            """{"type":"chat.updated","chatId":"c1","actorId":"u1","messageId":null,"at":"2026-12-15T10:00:00Z"}"""
        )
        assertEquals(ChatEventPayload.CHAT_UPDATED, chatUpdated.type)
        assertTrue(chatUpdated.type in ChatEventPayload.ALL)

        val userUpdated = json.decodeFromString<ChatEventPayload>(
            """{"type":"user.updated","chatId":null,"actorId":"u2","messageId":null,"at":"2026-12-15T10:00:00Z"}"""
        )
        assertEquals(ChatEventPayload.USER_UPDATED, userUpdated.type)
        assertEquals(null, userUpdated.chatId)
        assertEquals("u2", userUpdated.actorId)
        assertTrue(userUpdated.type in ChatEventPayload.ALL)

        // Участник с updatedAt (#48) — версия аватарки; без поля (старый сервер) — null.
        val withVersion = json.decodeFromString<ChatResponse>(
            """{"id":"c1","type":"DIRECT","participants":[{"userId":"u2","username":"bob","displayName":"Bob","updatedAt":"2026-12-15T10:00:00Z"}]}"""
        )
        assertEquals("2026-12-15T10:00:00Z", withVersion.participants[0].updatedAt)
        val legacy = json.decodeFromString<ChatResponse>(
            """{"id":"c1","type":"DIRECT","participants":[{"userId":"u2","username":"bob","displayName":"Bob"}]}"""
        )
        assertEquals(null, legacy.participants[0].updatedAt)
    }

    @Test
    fun chatDescriptionAndAvatarFields() {
        // #82: новый сервер присылает description/avatarUrl у GROUP/CHANNEL;
        // старый (или DIRECT/SECRET) — поля отсутствуют → null.
        val withProfile = json.decodeFromString<ChatResponse>(
            """{"id":"c1","type":"GROUP","title":"team","description":"обсуждаем важное",
               "avatarUrl":"/api/public/chats/c1/avatar","updatedAt":"2026-12-18T00:00:00Z"}"""
        )
        assertEquals("обсуждаем важное", withProfile.description)
        assertEquals("/api/public/chats/c1/avatar", withProfile.avatarUrl)

        val legacy = json.decodeFromString<ChatResponse>(
            """{"id":"c1","type":"DIRECT","title":null}"""
        )
        assertEquals(null, legacy.description)
        assertEquals(null, legacy.avatarUrl)

        // Пустая строка описания не отправляется (encodeDefaults=false): "" → "" на проводе,
        // но null-поля вообще не кодируются — запрос на очистку описания уходит как description="".
        val encoded = json.encodeToString(
            ru.spiritus.android.data.ChatProfileRequest.serializer(),
            ru.spiritus.android.data.ChatProfileRequest("")
        )
        assertEquals("""{"description":""}""", encoded)
    }

    @Test
    fun messageWithReplyQuote() {
        // #8: старый сервер не шлёт replyTo — поля по умолчанию; новый — цитата разбирается.
        val old = json.decodeFromString<ru.spiritus.android.data.MessageResponse>(
            """{"id":"m1","chatId":"c1","senderId":"u1","createdAt":"2026-12-15T10:00:00Z"}"""
        )
        assertEquals(null, old.replyTo)
        val reply = json.decodeFromString<ru.spiritus.android.data.MessageResponse>(
            """{"id":"m2","chatId":"c1","senderId":"u1","createdAt":"2026-12-15T10:01:00Z",
               "replyToMessageId":"m1","replyTo":{"id":"m1","senderId":"u2","senderDisplayName":"Анна","body":null,"kind":"VOICE","deleted":false}}"""
        )
        assertEquals("m1", reply.replyToMessageId)
        assertEquals("VOICE", reply.replyTo?.kind)
        assertEquals("Анна", reply.replyTo?.senderDisplayName)
    }

    @Test
    fun parsesInviteLinkDtos() {
        val link = json.decodeFromString<ru.spiritus.android.data.InviteLinkResponse>(
            """{"id":"i1","token":"tok","expiresAt":null,"usageLimit":10,"usageCount":2,"revoked":false,"createdBy":"u1","createdAt":"2026-12-24T10:00:00Z","x":1}""")
        assertEquals(10, link.usageLimit)
        assertEquals(2, link.usageCount)
        val p = json.decodeFromString<ru.spiritus.android.data.InviteLinkPreview>(
            """{"chatId":"c1","type":"CHANNEL","title":"T","avatarUrl":null,"participantsCount":5,"alreadyMember":true}""")
        assertEquals("CHANNEL", p.type)
        assertTrue(p.alreadyMember)
        assertEquals("""{"usageLimit":1}""", json.encodeToString(ru.spiritus.android.data.CreateInviteLinkRequest.serializer(), ru.spiritus.android.data.CreateInviteLinkRequest(null, 1)))
    }
}
