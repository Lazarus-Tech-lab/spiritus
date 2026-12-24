package ru.spiritus.android

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.spiritus.android.core.KeystoreCrypto
import ru.spiritus.android.core.SessionStore

/**
 * #492: миграция старой сессии `s_<serverId>_*` в аккаунт `(serverId, accountId)`:
 * с профилем — перенос токена/куок/E2EE-меток и удаление старых ключей;
 * без профиля — сброс; старый формат (accountId=null) работает как раньше.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = StartupTestApp::class)
class SessionStoreMigrationTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var store: SessionStore

    @Before
    fun setup() {
        FakeAndroidKeyStore.install()
        val app = RuntimeEnvironment.getApplication()
        prefs = app.getSharedPreferences("spiritus_secure", Context.MODE_PRIVATE)
        store = SessionStore(app)
    }

    /** Старые ключи до #492: `s_s1_access`, `s_s1_cookies`, `s_s1_user`, `s_s1_secret_hello_c1`. */
    private fun seedLegacy(userId: String? = "u1") {
        prefs.edit()
            .putString("s_s1_access", KeystoreCrypto.encrypt("tok-legacy"))
            .putString("s_s1_cookies", KeystoreCrypto.encrypt("cookie-jar"))
            .putBoolean("s_s1_secret_hello_c1", true)
            .apply()
        if (userId != null) {
            prefs.edit().putString(
                "s_s1_user",
                KeystoreCrypto.encrypt("""{"id":"$userId","username":"user1","displayName":"User One"}""")
            ).apply()
        }
    }

    @Test
    fun migratesWithProfileAndDeletesLegacyKeys() {
        seedLegacy()
        val acc = "s1:u1"
        assertEquals("tok-legacy", store.accessToken("s1", acc))
        assertEquals("cookie-jar", store.cookies("s1", acc))
        assertTrue(store.secretHelloSent("s1", acc, "c1"))
        assertTrue(store.hasSession("s1", acc))
        // Новые ключи в формате `s_<serverId>_a_<accountId>_<what>`.
        assertNotNull(prefs.getString("s_s1_a_s1:u1_access", null))
        // Старые ключи удалены.
        assertNull(prefs.getString("s_s1_access", null))
        assertNull(prefs.getString("s_s1_cookies", null))
        assertNull(prefs.getString("s_s1_user", null))
        assertFalse(prefs.getBoolean("s_s1_secret_hello_c1", false))
    }

    @Test
    fun withoutProfileLegacySessionIsReset() {
        seedLegacy(userId = null)
        assertNull(store.accessToken("s1", "s1:u1"))
        assertNull(prefs.getString("s_s1_access", null))
        assertNull(prefs.getString("s_s1_cookies", null))
    }

    @Test
    fun profileOfAnotherUserDoesNotMigrate() {
        seedLegacy(userId = "u2")
        // Обращение от имени другого аккаунта: чужую сессию не атрибутируем.
        assertNull(store.accessToken("s1", "s1:u1"))
        assertNull(prefs.getString("s_s1_access", null))
    }

    @Test
    fun legacyFormatStillWorksWithoutAccountId() {
        seedLegacy()
        // accountId=null — старый формат, миграция не запускается.
        assertEquals("tok-legacy", store.accessToken("s1"))
        assertNotNull(prefs.getString("s_s1_access", null))
        assertTrue(store.hasSession("s1"))
    }

    @Test
    fun accountsOnOneServerDoNotClobberEachOther() {
        store.saveAccessToken("s1", "tokA", "s1:uA")
        store.saveAccessToken("s1", "tokB", "s1:uB")
        store.saveCachedUser("s1", """{"id":"uA","username":"a","displayName":"A"}""", "s1:uA")
        store.saveCachedUser("s1", """{"id":"uB","username":"b","displayName":"B"}""", "s1:uB")
        assertEquals("tokA", store.accessToken("s1", "s1:uA"))
        assertEquals("tokB", store.accessToken("s1", "s1:uB"))
        assertEquals("""{"id":"uA","username":"a","displayName":"A"}""", store.cachedUser("s1", "s1:uA"))
        assertEquals("""{"id":"uB","username":"b","displayName":"B"}""", store.cachedUser("s1", "s1:uB"))
    }

    @Test
    fun clearRemovesOneAccountOrAll() {
        store.saveAccessToken("s1", "tokA", "s1:uA")
        store.saveAccessToken("s1", "tokB", "s1:uB")
        store.clear("s1", "s1:uA")
        assertNull(store.accessToken("s1", "s1:uA"))
        assertEquals("tokB", store.accessToken("s1", "s1:uB"))
        store.clear("s1") // удаление сервера — все ключи
        assertNull(store.accessToken("s1", "s1:uB"))
    }
}