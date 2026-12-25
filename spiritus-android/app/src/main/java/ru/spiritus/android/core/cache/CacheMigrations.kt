package ru.spiritus.android.core.cache

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 2 → 3 (#31, B8): кэш пользователей и очередь исходящих.
 * Реальная миграция, а не destructive: ожидающие отправки сообщения переживают обновление
 * приложения. SQL должен совпадать с тем, что Room генерирует для [CachedUser] и [OutboxEntry]
 * (типы, NOT NULL, PK), иначе Room не примет схему после миграции.
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `users` (" +
                "`id` TEXT NOT NULL, " +
                "`raw` TEXT NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `outbox` (" +
                "`id` TEXT NOT NULL, " +
                "`chatId` TEXT NOT NULL, " +
                "`clientNonce` TEXT NOT NULL, " +
                "`body` TEXT, " +
                "`nonce` TEXT, " +
                "`attachments` TEXT NOT NULL, " +
                "`replyToMessageId` TEXT, " +
                "`stickerId` TEXT, " +
                "`status` TEXT NOT NULL, " +
                "`attempts` INTEGER NOT NULL, " +
                "`lastError` TEXT, " +
                "`createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
    }
}

/** 3 → 4 (#160): цитата фрагмента в очереди исходящих. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `outbox` ADD COLUMN `quoteText` TEXT")
        db.execSQL("ALTER TABLE `outbox` ADD COLUMN `quoteOffset` INTEGER")
    }
}

/** 4 → 5 (#424): тема форума в очереди исходящих. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `outbox` ADD COLUMN `topicId` TEXT")
    }
}
