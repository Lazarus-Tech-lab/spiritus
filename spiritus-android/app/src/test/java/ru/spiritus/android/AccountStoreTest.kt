package ru.spiritus.android

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import ru.spiritus.android.core.AccountStore

/** #492: AccountStore — атомарные add/remove/setActive/list; повторный вход не дублирует. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = StartupTestApp::class)
class AccountStoreTest {

    private fun store() = AccountStore(RuntimeEnvironment.getApplication())

    @Test
    fun repeatedLoginDoesNotDuplicate() = runBlocking {
        val s = store()
        val a = s.upsertBy("srv1", "u1", "User One", "user1", touch = false)
        assertEquals("srv1:u1", a.id)
        val again = s.upsertBy("srv1", "u1", "User One v2", "user1", touch = false)
        assertEquals(a.id, again.id)
        assertEquals(1, s.accountsOnce().size)
        assertEquals("User One v2", s.byId(a.id)?.displayName)
    }

    @Test
    fun setActiveAndForServer() = runBlocking {
        val s = store()
        val a = s.upsertBy("srv1", "u1", "User One", "user1", touch = false)
        val b = s.upsertBy("srv1", "u2", "User Two", "user2", touch = false)
        val c = s.upsertBy("srv2", "u9", "User Nine", "user9", touch = false)
        assertEquals(2, s.forServer("srv1").size)
        assertEquals(1, s.forServer("srv2").size)
        assertNull(s.activeOnce())
        s.setActive(a.id)
        assertEquals(a.id, s.activeOnce()?.id)
        s.setActive(b.id)
        assertEquals(b.id, s.activeOnce()?.id)
        s.setActive(c.id)
        assertEquals(c.id, s.activeOnce()?.id)
        assertEquals(3, s.accountsOnce().size)
    }

    @Test
    fun removeDropsAccountAndClearsActive() = runBlocking {
        val s = store()
        val a = s.upsertBy("srv1", "u1", "User One", "user1", touch = false)
        s.upsertBy("srv1", "u2", "User Two", "user2", touch = false)
        s.setActive(a.id)
        s.remove(a.id)
        assertNull(s.byId(a.id))
        assertNull("активный сброшен после удаления", s.activeOnce())
        assertEquals(1, s.accountsOnce().size)
        // Повторный вход тем же (server,userId) создаёт запись заново.
        val revived = s.upsertBy("srv1", "u1", "User One", "user1", touch = false)
        assertEquals(a.id, revived.id)
        assertTrue(s.forServer("srv1").any { it.id == a.id })
    }

    @Test
    fun clearActiveKeepsAccounts() = runBlocking {
        val s = store()
        val a = s.upsertBy("srv1", "u1", "User One", "user1", touch = false)
        s.setActive(a.id)
        s.clearActive()
        assertNull(s.activeOnce())
        assertEquals(1, s.accountsOnce().size)
    }
}