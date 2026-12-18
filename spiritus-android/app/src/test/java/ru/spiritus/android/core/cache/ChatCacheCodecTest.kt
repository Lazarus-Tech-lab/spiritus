package ru.spiritus.android.core.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse

/**
 * #100: кодек кэша (cache-first) — JSON чатов и сообщений должен переживать
 * запись→чтение без потерь и старый кэш с новым приложением (и наоборот).
 */
class ChatCacheCodecTest {

    @Test
    fun chatRoundTrip() {
        val raw = """{"id":"c1","type":"GROUP","title":"team","unreadCount":3,"role":"OWNER",
            "participants":[{"userId":"u2","username":"bob","displayName":"Bob"}],
            "lastMessage":{"id":"m1","chatId":"c1","senderId":"u2","body":"привет","createdAt":"2026-12-18T10:00:00Z"},
            "chatFolderId":"f1"}"""
        val chat = ChatCacheCodec.decodeChat(raw)
        val encoded = ChatCacheCodec.encodeChat(chat)
        val decoded = ChatCacheCodec.decodeChat(encoded)

        assertEquals("c1", decoded.id)
        assertEquals("GROUP", decoded.type)
        assertEquals(3L, decoded.unreadCount)
        assertEquals("OWNER", decoded.role)
        assertEquals("f1", decoded.chatFolderId)
        assertEquals("привет", decoded.lastMessage?.body)
        assertEquals(chat, decoded)
    }

    @Test
    fun chatListRoundTripKeepsOrder() {
        val chats = listOf(
            ChatCacheCodec.decodeChat("""{"id":"c-self","type":"SELF","title":"Saved"}"""),
            ChatCacheCodec.decodeChat("""{"id":"c2","type":"DIRECT","title":null}"""),
            ChatCacheCodec.decodeChat("""{"id":"c3","type":"CHANNEL","title":"news"}""")
        )
        val decoded = ChatCacheCodec.decodeChats(ChatCacheCodec.encodeChats(chats))
        assertEquals(listOf("c-self", "c2", "c3"), decoded.map { it.id })
        assertEquals(chats, decoded)
    }

    @Test
    fun messageRoundTripKeepsSecretNonceAndReply() {
        val raw = """{"id":"m1","chatId":"c1","senderId":"u1","body":"v1.cipher.x","nonce":"v1.aes.abc",
            "createdAt":"2026-12-18T10:00:00Z","kind":"TEXT",
            "replyTo":{"id":"m0","senderId":"u2","senderDisplayName":"Анна","body":"старое","kind":"TEXT","deleted":false}}"""
        val message = ChatCacheCodec.decodeMessage(raw)
        val decoded = ChatCacheCodec.decodeMessage(ChatCacheCodec.encodeMessage(message))

        assertEquals("v1.cipher.x", decoded.body)
        assertEquals("v1.aes.abc", decoded.nonce)
        assertEquals("m0", decoded.replyToMessageId ?: decoded.replyTo?.id)
        assertEquals("Анна", decoded.replyTo?.senderDisplayName)
        assertEquals(message, decoded)
    }

    @Test
    fun unknownFieldsFromNewerAppAreIgnored() {
        // Кэш, записанный более новой версией приложения, старая должна уметь читать.
        val chat = ChatCacheCodec.decodeChat(
            """{"id":"c1","type":"DIRECT","title":null,"futureField":{"a":1},"anotherFlag":true}"""
        )
        assertEquals("c1", chat.id)
        assertTrue(ChatCacheCodec.encodeChat(chat).contains("\"id\":\"c1\""))
    }

    @Test
    fun corruptCacheThrowsInsteadOfReturningGarbage() {
        // Повреждённый кэш не должен молча превратиться в пустой список на уровне кодека:
        // обёртка ChatCache глотает ошибку и отдаёт пустоту — экран покажет загрузку с сети.
        var threw = false
        try {
            ChatCacheCodec.decodeChat("{not json")
        } catch (e: Exception) {
            threw = true
        }
        assertTrue(threw)
    }
}
