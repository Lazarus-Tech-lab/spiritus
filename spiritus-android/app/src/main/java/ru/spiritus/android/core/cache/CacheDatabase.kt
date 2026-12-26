package ru.spiritus.android.core.cache

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Дисковый кэш #100 (cache-first): список чатов, лента сообщений и сведения о чате.
 * Кэш переживает перезапуск: при старте приложение показывает его сразу, сеть догоняет фоном.
 * Это кэш, а не источник истины: любая успешная загрузка перезаписывает его,
 * «Очистить кэш» в настройках удаляет целиком.
 */
@Entity(tableName = "chats")
data class CachedChat(
    @PrimaryKey val id: String,
    /** Позиция в списке, как её отдал сервер (SELF-чат закреплён в начале). */
    val sortIndex: Int,
    /** ChatResponse целиком (JSON) — формат может меняться, кодек с ignoreUnknownKeys. */
    val raw: String
)

@Entity(tableName = "messages", primaryKeys = ["chatId", "id"])
data class CachedMessage(
    val chatId: String,
    val id: String,
    /** Позиция в ленте (серверный порядок), читается через ORDER BY seq. */
    val seq: Int,
    /** MessageResponse целиком (JSON), включая шифротекст SECRET-чатов. */
    val raw: String
)

@Entity(tableName = "chat_info")
data class CachedChatInfo(
    @PrimaryKey val id: String,
    /** ChatResponse одного чата — для шапки ленты, когда чата нет в первом списке. */
    val raw: String
)

@Entity(tableName = "chat_folders")
data class CachedChatFolder(
    @PrimaryKey val id: String,
    /** Позиция в списке, как её отдал сервер (sortOrder). */
    val sortIndex: Int,
    /** ChatFolderResponse целиком (JSON) — формат может меняться, кодек с ignoreUnknownKeys. */
    val raw: String
)

/** #31: пользователь для офлайн-показа профилей и имён (UserResponse целиком, JSON). */
@Entity(tableName = "users")
data class CachedUser(
    @PrimaryKey val id: String,
    val raw: String
)

/**
 * #31 (B8): строка очереди исходящих. Ждёт сети или ошибки сервера, переживает перезапуск
 * и обновление приложения (миграция 2→3). body/nonce уже подготовлены (для SECRET зашифрованы),
 * чтобы отправка из воркера не нуждалась в ключе чата.
 */
@Entity(tableName = "outbox")
data class OutboxEntry(
    @PrimaryKey val id: String,
    val chatId: String,
    /** Ключ идемпотентности на сервере: повтор после таймаута не создаёт дубль. */
    val clientNonce: String,
    val body: String?,
    /** Крипто-nonce SECRET-сообщения (у обычного — null). */
    val nonce: String?,
    /** JSON `List<PendingAttachment>`: локальные URI/файлы + какие вложения уже загружены. */
    val attachments: String,
    val replyToMessageId: String?,
    /** #160: цитата фрагмента (миграция 3→4). */
    val quoteText: String? = null,
    val quoteOffset: Int? = null,
    /** #424: тема форума (миграция 4→5); null — General / обычный чат. */
    val topicId: String? = null,
    val stickerId: String?,
    /** pending — ждёт/идёт отправка; error — ответ сервера (UI: «Не отправлено» + ретрай). */
    val status: String,
    val attempts: Int,
    val lastError: String?,
    /** Момент постановки в очередь (мс) — отправка строго по порядку. */
    val createdAt: Long
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_SENDING = "sending"
        const val STATUS_ERROR = "error"
    }
}

@Dao
interface CacheDao {
    @Query("SELECT * FROM chats ORDER BY sortIndex")
    suspend fun chats(): List<CachedChat>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChats(rows: List<CachedChat>)

    @Query("DELETE FROM chats")
    suspend fun clearChats()

    /** #605: убрать один чат (удалён / вышли). */
    @Query("DELETE FROM chats WHERE id = :id")
    suspend fun deleteChat(id: String)

    @Query("DELETE FROM chat_info WHERE id = :id")
    suspend fun deleteChatInfo(id: String)

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY seq")
    suspend fun messages(chatId: String): List<CachedMessage>

    /** #24: все закэшированные сообщения — для разбивки кэша по чатам. */
    @Query("SELECT * FROM messages ORDER BY chatId, seq")
    suspend fun allMessages(): List<CachedMessage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMessages(rows: List<CachedMessage>)

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    suspend fun clearMessages(chatId: String)

    @Query("SELECT raw FROM chat_info WHERE id = :id")
    suspend fun chatInfo(id: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChatInfo(row: CachedChatInfo)

    @Query("DELETE FROM chat_info")
    suspend fun clearChatInfo()

    @Query("SELECT * FROM chat_folders ORDER BY sortIndex")
    suspend fun folders(): List<CachedChatFolder>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putFolders(rows: List<CachedChatFolder>)

    @Query("DELETE FROM chat_folders")
    suspend fun clearFolders()

    @Query("DELETE FROM messages")
    suspend fun clearAllMessages()

    // ---- #31: кэш пользователей ----

    @Query("SELECT * FROM users WHERE id = :id")
    suspend fun user(id: String): CachedUser?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putUsers(rows: List<CachedUser>)

    @Query("DELETE FROM users")
    suspend fun clearUsers()

    // ---- #31: очередь исходящих ----

    @Query("SELECT * FROM outbox ORDER BY createdAt, id")
    suspend fun outbox(): List<OutboxEntry>

    @Query("SELECT * FROM outbox WHERE chatId = :chatId ORDER BY createdAt, id")
    suspend fun outboxForChat(chatId: String): List<OutboxEntry>

    @Query("SELECT * FROM outbox WHERE id = :id")
    suspend fun outboxEntry(id: String): OutboxEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putOutbox(row: OutboxEntry)

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun deleteOutbox(id: String)

    /** Статус/попытки: UPDATE безопасен и для строки, уже удалённой из очереди. */
    @Query("UPDATE outbox SET status = :status, attempts = attempts + :delta, lastError = :error WHERE id = :id")
    suspend fun updateOutboxStatus(id: String, status: String, delta: Int, error: String?)

    @Query("UPDATE outbox SET attachments = :attachments WHERE id = :id")
    suspend fun updateOutboxAttachments(id: String, attachments: String)
}

@Database(
    entities = [CachedChat::class, CachedMessage::class, CachedChatInfo::class, CachedChatFolder::class,
        CachedUser::class, OutboxEntry::class],
    // 2: таблица chat_folders для кэша папок пользователя.
    // 3 (#31): users — офлайн-профили, outbox — очередь исходящих (миграция 2→3, не destructive).
    // 5 (#424): outbox.topicId — тема форума для исходящих.
    version = 5,
    exportSchema = false
)
abstract class CacheDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao

    companion object {
        @Volatile
        private var instance: CacheDatabase? = null

        fun get(context: Context): CacheDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    CacheDatabase::class.java,
                    "spiritus_cache.db"
                )
                    // #31: таблицы 2→3 мигрируем по-настоящему — ожидающие отправки не теряем.
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    // Дальше кэш не критичен для работы: при несовместимости проще начать заново.
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
