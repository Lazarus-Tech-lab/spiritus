package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectLinkParseTest {
    @Test fun hostAndPort() = assertEquals("https://example.com:7788", parseConnectUrl("spiritus://connect?host=example.com&port=7788"))

    @Test fun noPort() = assertEquals("https://example.com", parseConnectUrl("spiritus://connect?host=example.com"))

    @Test fun ipAndHttp() = assertEquals("http://10.0.0.5:8080", parseConnectUrl("spiritus://connect?host=10.0.0.5&port=8080&scheme=http"))

    @Test fun badPort() = assertNull(parseConnectUrl("spiritus://connect?host=a.b&port=99999"))

    @Test fun badHost() = assertNull(parseConnectUrl("spiritus://connect?host=a.b/evil"))

    @Test fun noHost() = assertNull(parseConnectUrl("spiritus://connect?port=1"))

    @Test fun otherLinks() {
        assertNull(parseConnectUrl("spiritus://join/AbC123_-xyzAbC123_-xyz"))
        assertNull(parseConnectUrl(null))
    }
}
