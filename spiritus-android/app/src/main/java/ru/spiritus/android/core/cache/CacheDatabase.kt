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

@Dao
interface CacheDao {
    @Query("SELECT * FROM chats ORDER BY sortIndex")
    suspend fun chats(): List<CachedChat>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putChats(rows: List<CachedChat>)

    @Query("DELETE FROM chats")
    suspend fun clearChats()

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY seq")
    suspend fun messages(chatId: String): List<CachedMessage>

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
}

@Database(
    entities = [CachedChat::class, CachedMessage::class, CachedChatInfo::class, CachedChatFolder::class],
    // 2: таблица chat_folders для кэша папок пользователя.
    version = 2,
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
                    // Кэш не критичен для работы: при несовместимости схемы проще начать заново.
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { instance = it }
            }
    }
}
