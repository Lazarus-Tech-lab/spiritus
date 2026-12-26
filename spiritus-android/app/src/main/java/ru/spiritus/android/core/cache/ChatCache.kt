package ru.spiritus.android.core.cache

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import ru.spiritus.android.data.ChatFolderResponse
import ru.spiritus.android.data.ChatResponse
import ru.spiritus.android.data.MessageResponse
import ru.spiritus.android.data.ParticipantResponse
import ru.spiritus.android.data.UserResponse

/** Сколько последних сообщений чата держим в кэше (#100). */
private const val MAX_CACHED_MESSAGES = 500

/**
 * Чистый JSON-кодек кэша: без Android и Room, поэтому покрывается JVM-тестами.
 * ignoreUnknownKeys — чтобы старое приложение читал кэш, записанный новым (и наоборот).
 */
internal object ChatCacheCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    fun encodeChat(chat: ChatResponse): String =
        json.encodeToString(ChatResponse.serializer(), chat)

    fun decodeChat(raw: String): ChatResponse =
        json.decodeFromString(ChatResponse.serializer(), raw).withoutNowPlaying()

    /** #573: «что слушает» эфемерно (TTL 60 с) — из кэша не восстанавливаем, иначе офлайн висит старый трек. */
    private fun ChatResponse.withoutNowPlaying(): ChatResponse =
        if (participants.none { it.nowPlaying != null }) this
        else copy(participants = participants.map { it.copy(nowPlaying = null) })

    fun encodeMessage(message: MessageResponse): String =
        json.encodeToString(MessageResponse.serializer(), message)

    fun decodeMessage(raw: String): MessageResponse =
        json.decodeFromString(MessageResponse.serializer(), raw)

    fun encodeChats(chats: List<ChatResponse>): String =
        json.encodeToString(ListSerializer(ChatResponse.serializer()), chats)

    fun decodeChats(raw: String): List<ChatResponse> =
        json.decodeFromString(ListSerializer(ChatResponse.serializer()), raw).map { it.withoutNowPlaying() }

    fun encodeFolders(folders: List<ChatFolderResponse>): String =
        json.encodeToString(ListSerializer(ChatFolderResponse.serializer()), folders)

    fun decodeFolders(raw: String): List<ChatFolderResponse> =
        json.decodeFromString(ListSerializer(ChatFolderResponse.serializer()), raw)

    fun encodeUser(user: UserResponse): String =
        json.encodeToString(UserResponse.serializer(), user)

    fun decodeUser(raw: String): UserResponse =
        json.decodeFromString(UserResponse.serializer(), raw).copy(nowPlaying = null)
}

/**
 * Кэш списка чатов, ленты сообщений и сведений о чате (#100, cache-first).
 * Все операции уходят в [Dispatchers.IO], любая ошибка глотается:
 * кэш не должен ломать экран — только сделать запуск быстрее и дать данные офлайн.
 */
object ChatCache {

    suspend fun loadChats(context: Context): List<ChatResponse> = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().chats()
                .mapNotNull { row -> runCatching { ChatCacheCodec.decodeChat(row.raw) }.getOrNull() }
        }
    }.getOrDefault(emptyList())

    suspend fun saveChats(context: Context, chats: List<ChatResponse>) {
        runCatching {
            withContext(Dispatchers.IO) {
                val db = CacheDatabase.get(context)
                val rows = chats.mapIndexed { index, chat -> CachedChat(chat.id, index, ChatCacheCodec.encodeChat(chat)) }
                db.withTransaction {
                    db.cacheDao().clearChats()
                    db.cacheDao().putChats(rows)
                }
            }
        }
    }

    suspend fun loadMessages(context: Context, chatId: String): List<MessageResponse> = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().messages(chatId)
                .mapNotNull { row -> runCatching { ChatCacheCodec.decodeMessage(row.raw) }.getOrNull() }
        }
    }.getOrDefault(emptyList())

    suspend fun saveMessages(context: Context, chatId: String, messages: List<MessageResponse>) {
        runCatching {
            val capped = messages.takeLast(MAX_CACHED_MESSAGES)
            withContext(Dispatchers.IO) {
                val db = CacheDatabase.get(context)
                val rows = capped.mapIndexed { index, message ->
                    CachedMessage(chatId, message.id, index, ChatCacheCodec.encodeMessage(message))
                }
                db.withTransaction {
                    db.cacheDao().clearMessages(chatId)
                    db.cacheDao().putMessages(rows)
                }
            }
        }
    }

    /**
     * #24: сообщения всех чатов, сгруппированные по чату — для разбивки кэша по чатам.
     * Раскодывается только то, что может нести вложения (см. CacheUsageReader).
     */
    suspend fun loadAllMessages(context: Context): Map<String, List<MessageResponse>> = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().allMessages()
                .mapNotNull { row ->
                    // Дешёвый отсев: текстовые сообщения вложений не несут, JSON не раскодируем.
                    if (!row.raw.contains("\"attachments\":[") && !row.raw.contains("\"stickerId\"")) {
                        null
                    } else {
                        runCatching { ChatCacheCodec.decodeMessage(row.raw) }.getOrNull()
                            ?.let { row.chatId to it }
                    }
                }
                .groupBy({ it.first }, { it.second })
        }
    }.getOrDefault(emptyMap())

    /** #605: чат удалён или мы из него вышли — убрать из ленты, шапки и сообщений кэша. */
    suspend fun forgetChat(context: Context, chatId: String) {
        runCatching {
            withContext(Dispatchers.IO) {
                val db = CacheDatabase.get(context)
                db.withTransaction {
                    val dao = db.cacheDao()
                    dao.deleteChat(chatId)
                    dao.deleteChatInfo(chatId)
                    dao.clearMessages(chatId)
                }
            }
        }
    }

    suspend fun loadChatInfo(context: Context, chatId: String): ChatResponse? = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().chatInfo(chatId)
                ?.let { raw -> runCatching { ChatCacheCodec.decodeChat(raw) }.getOrNull() }
        }
    }.getOrNull()

    suspend fun saveChatInfo(context: Context, chat: ChatResponse) {
        runCatching {
            withContext(Dispatchers.IO) {
                CacheDatabase.get(context).cacheDao()
                    .putChatInfo(CachedChatInfo(chat.id, ChatCacheCodec.encodeChat(chat)))
            }
        }
    }

    suspend fun loadFolders(context: Context): List<ChatFolderResponse> = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().folders()
                // В строке — JSON-список из одного папки; повреждённую строку пропускаем.
                .mapNotNull { row -> runCatching { ChatCacheCodec.decodeFolders(row.raw).firstOrNull() }.getOrNull() }
        }
    }.getOrDefault(emptyList())

    suspend fun saveFolders(context: Context, folders: List<ChatFolderResponse>) {
        runCatching {
            withContext(Dispatchers.IO) {
                val db = CacheDatabase.get(context)
                val rows = folders.mapIndexed { index, folder ->
                    CachedChatFolder(folder.id, folder.sortOrder ?: index, ChatCacheCodec.encodeFolders(listOf(folder)))
                }
                db.withTransaction {
                    db.cacheDao().clearFolders()
                    db.cacheDao().putFolders(rows)
                }
            }
        }
    }

    // ---- #31: кэш пользователей (профили и имена без сети) ----

    suspend fun loadUser(context: Context, id: String): UserResponse? = runCatching {
        withContext(Dispatchers.IO) {
            CacheDatabase.get(context).cacheDao().user(id)
                ?.let { row -> runCatching { ChatCacheCodec.decodeUser(row.raw) }.getOrNull() }
        }
    }.getOrNull()

    suspend fun saveUser(context: Context, user: UserResponse) {
        saveUsers(context, listOf(user))
    }

    suspend fun saveUsers(context: Context, users: List<UserResponse>) {
        if (users.isEmpty()) return
        runCatching {
            withContext(Dispatchers.IO) {
                CacheDatabase.get(context).cacheDao()
                    .putUsers(users.map { CachedUser(it.id, ChatCacheCodec.encodeUser(it)) })
            }
        }
    }

    /**
     * Участники чата как пользователи (#31): ParticipantResponse не имеет id в том же виде,
     * но поля совпадают — кладём в кэш, чтобы офлайн-экраны показывали имена и аватарки.
     */
    suspend fun saveParticipants(context: Context, chats: Collection<ChatResponse>) {
        val users = chats.flatMap { it.participants }.map { p ->
            UserResponse(
                id = p.userId,
                username = p.username,
                displayName = p.displayName,
                avatarUrl = p.avatarUrl,
                statusText = p.statusText,
                online = p.online,
                lastSeenAt = p.lastSeenAt,
                updatedAt = p.updatedAt,
                // #573: «что слушает» эфемерно (TTL 60 с) — в офлайн-кэш не кладём, иначе в шапке висит старый трек.
                nowPlaying = null
            )
        }
        saveUsers(context, users)
    }

    /** Полная очистка — кнопка «Очистить кэш» в настройках. Очередь исходящих (#31) не трогаем. */
    suspend fun clear(context: Context) {
        runCatching {
            withContext(Dispatchers.IO) {
                val db = CacheDatabase.get(context)
                db.withTransaction {
                    val dao = db.cacheDao()
                    dao.clearChats()
                    dao.clearAllMessages()
                    dao.clearChatInfo()
                    dao.clearFolders()
                    dao.clearUsers()
                }
            }
        }
    }
}
