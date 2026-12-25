package ru.spiritus.android.core.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.spiritus.android.data.ChatFolderResponse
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

    /** #573: «что слушает» эфемерно — из кэша (чат, список, пользователь) не восстанавливается. */
    @Test
    fun nowPlayingIsNotRestoredFromCache() {
        val raw = """{"id":"c1","type":"DIRECT","participants":[{"userId":"u2","username":"bob","displayName":"Bob","nowPlaying":"Muse — Uprising"}]}"""
        assertEquals(null, ChatCacheCodec.decodeChat(raw).participants.single().nowPlaying)
        assertEquals(null, ChatCacheCodec.decodeChats("[$raw]").single().participants.single().nowPlaying)
        val user = ChatCacheCodec.decodeUser("""{"id":"u2","username":"bob","displayName":"Bob","nowPlaying":"Muse — Uprising"}""")
        assertEquals(null, user.nowPlaying)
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

    @Test
    fun folderRoundTrip() {
        // Папки пользователя (#кэш папок): запись→чтение без потерь, включая цвет и sortOrder.
        val raw = """[{"id":"f1","userId":"u1","title":"Работа","color":"#FF7043",
            "sortOrder":2,"createdAt":"2026-12-01T10:00:00Z","updatedAt":"2026-12-10T10:00:00Z","chatCount":5}]"""
        val folder = ChatCacheCodec.decodeFolders(raw).first()
        val encoded = ChatCacheCodec.encodeFolders(listOf(folder))
        val decoded = ChatCacheCodec.decodeFolders(encoded).first()

        assertEquals("f1", decoded.id)
        assertEquals("Работа", decoded.title)
        assertEquals("#FF7043", decoded.color)
        assertEquals(2, decoded.sortOrder)
        assertEquals(5L, decoded.chatCount)
        assertEquals(folder, decoded)
    }

    @Test
    fun folderListRoundTripKeepsOrder() {
        // Порядок из ответа сервера (sortOrder) должен пережить кэш.
        val folders = listOf(
            ChatFolderResponse(id = "f2", title = "Лента", color = "#42A5F5", sortOrder = 0, chatCount = 1),
            ChatFolderResponse(id = "f1", title = "Работа", color = null, sortOrder = 1)
        )
        val decoded = ChatCacheCodec.decodeFolders(ChatCacheCodec.encodeFolders(folders))
        assertEquals(listOf("f2", "f1"), decoded.map { it.id })
        assertEquals(folders, decoded)
    }

    @Test
    fun folderUnknownFieldsFromNewerAppAreIgnored() {
        // Кэш, записанный более новой версией приложения, старая должна уметь читать.
        val folders = ChatCacheCodec.decodeFolders(
            """[{"id":"f1","title":"Чаты","futureField":{"a":1},"anotherFlag":true}]"""
        )
        assertEquals("f1", folders.first().id)
        assertTrue(ChatCacheCodec.encodeFolders(folders).contains("\"id\":\"f1\""))
    }

    @Test
    fun userRoundTrip() {
        // #31: кэш пользователей — профиль переживает запись→чтение без потерь.
        val raw = """{"id":"u2","username":"bob","displayName":"Bob","avatarUrl":"/a.png",
            "statusText":"в сети","online":true,"lastSeenAt":"2026-12-19T10:00:00Z",
            "updatedAt":"2026-12-19T09:00:00Z"}"""
        val user = ChatCacheCodec.decodeUser(raw)
        val decoded = ChatCacheCodec.decodeUser(ChatCacheCodec.encodeUser(user))

        assertEquals("u2", decoded.id)
        assertEquals("bob", decoded.username)
        assertEquals("Bob", decoded.displayName)
        assertTrue(decoded.online)
        assertEquals(user, decoded)
    }

    @Test
    fun userUnknownFieldsFromNewerAppAreIgnored() {
        // Кэш, записанный более новой версией приложения, старая должна уметь читать.
        val user = ChatCacheCodec.decodeUser(
            """{"id":"u2","username":"bob","displayName":"Bob","futureField":{"a":1}}"""
        )
        assertEquals("u2", user.id)
        assertTrue(ChatCacheCodec.encodeUser(user).contains("\"id\":\"u2\""))
    }
}
