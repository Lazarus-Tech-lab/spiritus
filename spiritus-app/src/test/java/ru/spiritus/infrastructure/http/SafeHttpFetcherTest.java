package ru.spiritus.infrastructure.http;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class SafeHttpFetcherTest {
    final SafeHttpFetcher fetcher = new SafeHttpFetcher();

    private void assertBlocked(String url) {
        assertThrows(IOException.class, () -> fetcher.fetch(URI.create(url), 1024), url);
    }

    @Test
    void blocksNonHttpSchemes() {
        assertBlocked("file:///etc/passwd");
        assertBlocked("ftp://example.com/x");
        assertBlocked("gopher://example.com/");
    }

    @Test
    void blocksPrivateLoopbackAndLinkLocalAddresses() {
        assertBlocked("http://127.0.0.1/");
        assertBlocked("http://localhost/");
        assertBlocked("http://10.1.2.3/");
        assertBlocked("http://192.168.0.1/");
        assertBlocked("http://172.16.5.5/");
        assertBlocked("http://169.254.169.254/latest/meta-data");
        assertBlocked("http://0.0.0.0/");
        assertBlocked("http://[::1]/");
        assertBlocked("http://[fd00::1]/");
        assertBlocked("http://100.64.0.1/");
    }

    @Test
    void blocksHostnameResolvingToPrivateAddress() throws Exception {
        SafeHttpFetcher rebinding = new SafeHttpFetcher(h -> {
            try { return new InetAddress[]{InetAddress.getByName("93.184.216.34"), InetAddress.getByName("10.0.0.5")}; }
            catch (Exception e) { throw new IllegalStateException(e); }
        });
        assertThrows(IOException.class, () -> rebinding.fetch(URI.create("http://evil.example/"), 1024));
    }

    @Test
    void publicAddressClassification() throws Exception {
        assertTrue(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("93.184.216.34")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("224.0.0.1")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("::ffff:127.0.0.1")));
    }

    @Test
    void embeddedIpv4InIpv6IsChecked() throws Exception {
        // IPv4-compatible ::a.b.c.d
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("::7f00:1")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("::a00:1")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("::c0a8:101")));
        // NAT64 64:ff9b::/96
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("64:ff9b::7f00:1")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("64:ff9b::a9fe:a9fe")));
        assertTrue(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("64:ff9b::5db8:d822")));
        // 6to4 2002::/16
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("2002:7f00:1::1")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("2002:a9fe:a9fe::")));
        assertFalse(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("2002:c0a8:101::1")));
        assertTrue(SafeHttpFetcher.isPublicAddress(InetAddress.getByName("2002:5db8:d822::1")));
    }

    @Test
    void bodyIsCappedAtLimit() throws Exception {
        String raw = "HTTP/1.0 200 OK\r\nContent-Type: text/html\r\n\r\n" + "x".repeat(5000);
        var r = SafeHttpFetcher.readResponse(new ByteArrayInputStream(raw.getBytes(StandardCharsets.ISO_8859_1)),
                1000, System.currentTimeMillis() + 5000);
        assertEquals(200, r.status());
        assertEquals(1000, r.body().length);
        assertTrue(r.truncated());
        assertEquals("text/html", r.contentType());
    }

    @Test
    void parsesRedirectLocation() throws Exception {
        String raw = "HTTP/1.1 301 Moved\r\nLocation: https://b.com/\r\n\r\n";
        var r = SafeHttpFetcher.readResponse(new ByteArrayInputStream(raw.getBytes(StandardCharsets.ISO_8859_1)),
                1000, System.currentTimeMillis() + 5000);
        assertEquals(301, r.status());
        assertEquals("https://b.com/", r.location());
        assertFalse(r.truncated());
    }

    @Test
    void longTimeoutOverloadKeepsAddressChecks() {
        // #735: загрузка файлов ботов по URL (общий таймаут 30 с) проверяет адрес так же строго
        for (String url : new String[]{"http://127.0.0.1/", "http://10.0.0.1/x", "http://169.254.169.254/", "http://[fd00::1]/",
                "http://192.168.1.1/", "file:///etc/passwd"}) {
            assertThrows(IOException.class, () -> fetcher.fetch(URI.create(url), 20L * 1024 * 1024, 30_000), url);
        }
    }

    @Test
    void readResponseHonoursDeadline() {
        byte[] raw = "HTTP/1.0 200 OK\r\nContent-Type: text/plain\r\n\r\nbody".getBytes(StandardCharsets.ISO_8859_1);
        assertThrows(IOException.class, () -> SafeHttpFetcher.readResponse(new ByteArrayInputStream(raw), 100,
                System.currentTimeMillis() - 1));
    }
}
