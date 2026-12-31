package ru.spiritus.android

import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import ru.spiritus.android.core.cache.MIGRATION_4_5
import ru.spiritus.android.core.cache.OutboxEntry
import ru.spiritus.android.data.SendSpec
import ru.spiritus.android.data.historyPath
import ru.spiritus.android.ui.Dest
import ru.spiritus.android.ui.destFromKey
import ru.spiritus.android.ui.encode
import ru.spiritus.android.ui.topicMatches

/** #577: URL истории с темой, проход topicId через SendSpec/OutboxEntry, миграция 4→5, General. */
@RunWith(RobolectricTestRunner::class)
class TopicsPlumbingTest {
    @Test fun historyUrlHasTopicId() {
        assertTrue(historyPath("c", null, null, null, 50, "t 1").endsWith("&topicId=t+1"))
        assertFalse(historyPath("c", null, null, null, 50, null).contains("topicId"))
    }

    @Test fun topicIdPassesSpecToEntry() {
        val spec = SendSpec(chatId = "c", body = "x", topicId = "t1")
        assertEquals("t1", spec.topicId)
        val row = OutboxEntry(
            id = "r", chatId = spec.chatId, clientNonce = "n", body = spec.body, nonce = null, attachments = "[]",
            replyToMessageId = null, topicId = spec.topicId, stickerId = null, status = OutboxEntry.STATUS_PENDING,
            attempts = 0, lastError = null, createdAt = 1
        )
        assertEquals("t1", row.topicId)
        assertNull(SendSpec(chatId = "c").topicId)
    }

    @Test fun generalHintSurvivesDestCodec() {
        val d = Dest.Chat("c", null, "g", true)
        assertEquals(d, destFromKey(d.encode()))
        // General принимает null и свой id
        assertTrue(topicMatches("g", true, null))
        assertTrue(topicMatches("g", true, "g"))
        assertFalse(topicMatches("g", true, "other"))
    }

    @Test fun migration4to5AddsTopicColumn() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(4, MIGRATION_4_5.startVersion); assertEquals(5, MIGRATION_4_5.endVersion)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx).name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE outbox (id TEXT NOT NULL PRIMARY KEY, chatId TEXT NOT NULL)")
                    }
                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, o: Int, n: Int) {}
                }).build()
        )
        val db = helper.writableDatabase
        MIGRATION_4_5.migrate(db)
        db.query("PRAGMA table_info(outbox)").use { c ->
            val names = generateSequence { if (c.moveToNext()) c.getString(c.getColumnIndexOrThrow("name")) else null }.toList()
            assertTrue(names.contains("topicId"))
        }
        helper.close()
    }
}
