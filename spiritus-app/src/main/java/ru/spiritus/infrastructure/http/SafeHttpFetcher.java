package ru.spiritus.infrastructure.http;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.LinkFetcher;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Function;

/**
 * #19: минимальный HTTP/1.0-клиент для превью ссылок. Защита от SSRF: только http/https, все разрешённые адреса хоста
 * должны быть публичными, соединение идёт именно к проверенному адресу (DNS-rebinding невозможен),
 * редиректы не выполняются (их перепроверяет вызывающий на каждом хопе), общий таймаут и лимит размера.
 */
@Component
public class SafeHttpFetcher implements LinkFetcher {
    static final int CONNECT_TIMEOUT_MS = 3000;
    static final int READ_TIMEOUT_MS = 3000;
    static final long TOTAL_TIMEOUT_MS = 6000;
    private static final int MAX_HEADER_LINE = 8192;
    private static final int MAX_HEADERS = 100;

    private final Function<String, InetAddress[]> resolver;

    public SafeHttpFetcher() {
        this(host -> {
            try { return InetAddress.getAllByName(host); } catch (java.net.UnknownHostException e) { throw new IllegalStateException(e); }
        });
    }

    /** Для тестов: подменяемый резолвер имён. */
    SafeHttpFetcher(Function<String, InetAddress[]> resolver) { this.resolver = resolver; }

    /** Публичный ли адрес: не loopback/link-local/private/multicast/unspecified/CGNAT/ULA/benchmark. */
    public static boolean isPublicAddress(InetAddress a) {
        if (a == null || a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int b0 = b[0] & 0xff, b1 = b[1] & 0xff, b2 = b[2] & 0xff;
            if (b0 == 0) return false;
            if (b0 == 100 && b1 >= 64 && b1 <= 127) return false;       // 100.64.0.0/10
            if (b0 == 192 && b1 == 0 && b2 == 0) return false;          // 192.0.0.0/24
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return false;      // 198.18.0.0/15
            if (b0 >= 240) return false;                                 // reserved + broadcast
        } else if (b.length == 16) {
            if ((b[0] & 0xfe) == 0xfc) return false;                     // fc00::/7
            boolean zero12 = true;
            for (int i = 0; i < 12; i++) if (b[i] != 0) { zero12 = false; break; }
            if (zero12) return embeddedPublic(b, 12);                    // ::a.b.c.d (IPv4-compatible)
            boolean nat64 = (b[0] & 0xff) == 0x00 && (b[1] & 0xff) == 0x64 && (b[2] & 0xff) == 0xff && (b[3] & 0xff) == 0x9b;
            if (nat64) {
                boolean mid = true;
                for (int i = 4; i < 12; i++) if (b[i] != 0) { mid = false; break; }
                if (mid) return embeddedPublic(b, 12);                   // 64:ff9b::/96
                if (b[4] == 0 && (b[5] & 0xff) == 0x01) return false;   // 64:ff9b:1::/48 (local-use NAT64)
            }
            if ((b[0] & 0xff) == 0x20 && (b[1] & 0xff) == 0x02) return embeddedPublic(b, 2); // 2002::/16 (6to4)
        }
        return true;
    }

    /** Вложенный в IPv6 адрес IPv4 (4 байта с offset) должен быть публичным. */
    private static boolean embeddedPublic(byte[] b, int offset) {
        try {
            return isPublicAddress(InetAddress.getByAddress(new byte[]{b[offset], b[offset + 1], b[offset + 2], b[offset + 3]}));
        } catch (java.net.UnknownHostException e) {
            return false;
        }
    }

    @Override
    public Response fetch(URI uri, long maxBytes) throws IOException {
        return fetch(uri, maxBytes, TOTAL_TIMEOUT_MS);
    }

    /** #735: общий таймаут задаётся вызывающим (файлы ботов — 30 с); чтение сокета — не дольше 10 с при длинном лимите. */
    @Override
    public Response fetch(URI uri, long maxBytes, long totalTimeoutMs) throws IOException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) throw new IOException("scheme not allowed");
        String host = uri.getHost();
        if (host == null || host.isBlank()) throw new IOException("no host");
        if (uri.getUserInfo() != null) throw new IOException("userinfo not allowed");
        boolean https = scheme.equals("https");
        int port = uri.getPort() > 0 ? uri.getPort() : (https ? 443 : 80);

        InetAddress[] addresses;
        try {
            addresses = resolver.apply(host.startsWith("[") ? host.substring(1, host.length() - 1) : host);
        } catch (RuntimeException e) {
            throw new IOException("cannot resolve host", e);
        }
        if (addresses == null || addresses.length == 0) throw new IOException("cannot resolve host");
        for (InetAddress a : addresses) {
            if (!isPublicAddress(a)) throw new IOException("address not allowed");
        }

        long deadline = System.currentTimeMillis() + totalTimeoutMs;
        Socket raw = new Socket();
        try {
            raw.connect(new InetSocketAddress(addresses[0], port), CONNECT_TIMEOUT_MS);
            raw.setSoTimeout(totalTimeoutMs > TOTAL_TIMEOUT_MS ? 10_000 : READ_TIMEOUT_MS);
            Socket socket = raw;
            if (https) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(raw, host, port, true);
                SSLParameters p = ssl.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(p);
                ssl.startHandshake();
                socket = ssl;
            }
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
            String hostHeader = host + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
            // Длинный таймаут — загрузка файла ботом (#735): любой тип, иначе часть серверов ответит 406.
            String accept = totalTimeoutMs > TOTAL_TIMEOUT_MS ? "*/*" : "text/html,image/*;q=0.8";
            String req = "GET " + path + " HTTP/1.0\r\nHost: " + hostHeader
                    + "\r\nUser-Agent: Mozilla/5.0 (compatible; SpiritusLinkPreview/1.0)"
                    + "\r\nAccept: " + accept + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(req.getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            return readResponse(socket.getInputStream(), maxBytes, deadline);
        } finally {
            try { raw.close(); } catch (IOException ignored) { }
        }
    }

    static Response readResponse(InputStream in, long maxBytes, long deadline) throws IOException {
        String status = readLine(in);
        if (status == null || !status.startsWith("HTTP/")) throw new IOException("bad response");
        String[] parts = status.split(" ", 3);
        if (parts.length < 2) throw new IOException("bad status");
        int code;
        try { code = Integer.parseInt(parts[1].trim()); } catch (NumberFormatException e) { throw new IOException("bad status"); }
        String location = null, contentType = null;
        for (int i = 0; ; i++) {
            if (i > MAX_HEADERS) throw new IOException("too many headers");
            String line = readLine(in);
            if (line == null) throw new IOException("unexpected eof");
            if (line.isEmpty()) break;
            int c = line.indexOf(':');
            if (c <= 0) continue;
            String name = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(c + 1).trim();
            if (name.equals("location")) location = value;
            else if (name.equals("content-type")) contentType = value;
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        boolean truncated = false;
        while (true) {
            if (System.currentTimeMillis() > deadline) throw new IOException("timeout");
            int n = in.read(buf);
            if (n < 0) break;
            long room = maxBytes - body.size();
            if (n > room) {
                body.write(buf, 0, (int) room);
                truncated = true;
                break;
            }
            body.write(buf, 0, n);
        }
        return new Response(code, location, contentType, body.toByteArray(), truncated);
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') {
                int len = sb.length();
                if (len > 0 && sb.charAt(len - 1) == '\r') sb.setLength(len - 1);
                return sb.toString();
            }
            sb.append((char) c);
            if (sb.length() > MAX_HEADER_LINE) throw new IOException("header too long");
        }
        return sb.length() == 0 ? null : sb.toString();
    }
}
