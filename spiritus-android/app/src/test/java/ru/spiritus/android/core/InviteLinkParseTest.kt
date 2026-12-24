package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkParseTest {
    private val tok = "AbC123_-xyzAbC123_-xyz"
    private val srv = "https://h:7788/"

    @Test fun customScheme() = assertEquals(tok, parseInviteToken("spiritus://join/$tok"))

    @Test fun httpsOwnServer() = assertEquals(tok, parseInviteToken("https://h:7788/join/$tok", srv))

    @Test fun trailingSlashAndQuery() {
        assertEquals(tok, parseInviteToken("https://h:7788/join/$tok/", srv))
        assertEquals(tok, parseInviteToken("https://h:7788/join/$tok?x=1", srv))
    }

    @Test fun foreignHostIsNotInvite() {
        assertNull(parseInviteToken("https://example.com/join/$tok", srv))
        assertNull(parseInviteToken("https://h:7788/join/$tok"))
        assertNull(parseInviteToken("https://h:9999/join/$tok", srv))
    }

    @Test fun garbage() {
        assertNull(parseInviteToken(null))
        assertNull(parseInviteToken(""))
        assertNull(parseInviteToken("https://h:7788/other/$tok", srv))
        assertNull(parseInviteToken("spiritus://join/"))
        assertNull(parseInviteToken("spiritus://join/a b"))
        assertNull(parseInviteToken("ftp://h:7788/join/$tok", srv))
    }

    @Test fun buildsUrl() = assertEquals("https://h:7788/join/$tok", inviteUrl("https://h:7788/", tok))
}
