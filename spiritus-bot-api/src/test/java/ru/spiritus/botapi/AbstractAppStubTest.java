package ru.spiritus.botapi;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** #735: заглушка внутреннего API spiritus-app для тестов медиа, URL-загрузки и пересылки/копирования. */
abstract class AbstractAppStubTest extends AbstractBotApiTest {
    static final String SECRET = "stub-media-secret";
    static final HttpServer APP;
    /** «METHOD uri body» — все запросы к заглушке; загрузки файла — «UPLOAD kind name type length». */
    static final List<String> CALLS = new CopyOnWriteArrayList<>();
    static final UUID UPLOADED = UUID.fromString("00000000-0000-0000-0000-00000000f001");
    static final UUID KNOWN = UUID.fromString("00000000-0000-0000-0000-00000000f002");
    static volatile String urlError;
    static volatile boolean pollStopError;
    static volatile String lastKind = "IMAGE";
    static volatile String lastName = "a.png";
    static volatile String lastType = "image/png";
    static volatile long lastLength = 3;

    private static final Pattern ATTACH = Pattern.compile("\"attachmentIds\":\\[\"([0-9a-f-]{36})\"");
    private static final Pattern KIND = Pattern.compile("\"kind\":\"(\\w+)\"");

    static {
        try {
            APP = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        APP.createContext("/internal/bots/", ex -> {
            byte[] in = ex.getRequestBody().readAllBytes();
            String body = new String(in, StandardCharsets.UTF_8);
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            int code = 200;
            String out;
            byte[] raw = null;
            if (method.equals("POST") && path.endsWith("/files")) {
                lastKind = ex.getRequestHeaders().getFirst("X-Kind");
                lastName = URLDecoder.decode(ex.getRequestHeaders().getFirst("X-File-Name"), StandardCharsets.UTF_8);
                lastType = ex.getRequestHeaders().getFirst("X-Content-Type");
                lastLength = in.length;
                CALLS.add("UPLOAD " + lastKind + " " + lastName + " " + lastType + " " + in.length);
                code = 201;
                out = file(UPLOADED, lastKind, lastName, lastType, in.length);
            } else if (method.equals("POST") && path.endsWith("/files/url")) {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                Matcher k = KIND.matcher(body);
                lastKind = k.find() ? k.group(1) : "DOCUMENT";
                lastName = "remote.bin";
                lastType = "application/octet-stream";
                lastLength = 5;
                if (urlError != null) {
                    code = 400;
                    out = "{\"code\":\"validation\",\"message\":\"" + urlError + "\"}";
                } else {
                    code = 201;
                    out = file(UPLOADED, lastKind, lastName, lastType, 5);
                }
            } else if (method.equals("GET") && path.endsWith("/content")) {
                CALLS.add(method + " " + ex.getRequestURI());
                if (path.contains(KNOWN.toString())) {
                    raw = "hello".getBytes(StandardCharsets.UTF_8);
                    out = "";
                } else {
                    code = 400;
                    out = "{\"message\":\"wrong file_id\"}";
                }
            } else if (method.equals("GET") && path.contains("/files/")) {
                CALLS.add(method + " " + ex.getRequestURI());
                if (path.endsWith(KNOWN.toString())) {
                    out = file(KNOWN, "DOCUMENT", "known.pdf", "application/pdf", 5);
                } else if (path.endsWith(UPLOADED.toString())) {
                    out = file(UPLOADED, lastKind, lastName, lastType, lastLength);
                } else {
                    code = 400;
                    out = "{\"message\":\"wrong file_id\"}";
                }
            } else if (method.equals("POST") && path.endsWith("/polls")) {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                code = 201;
                out = "{\"messageId\":\"" + UUID.randomUUID() + "\",\"chatId\":\"" + CHAT + "\",\"chatSeq\":60,"
                        + "\"createdAt\":\"2026-12-31T10:00:00Z\",\"poll\":" + poll(false) + "}";
            } else if (method.equals("POST") && path.endsWith("/poll/close")) {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                if (pollStopError) {
                    code = 400;
                    out = "{\"message\":\"message can't be stopped\"}";
                } else {
                    out = poll(true);
                }
            } else if (method.equals("POST") && (path.endsWith("/messages/forward") || path.endsWith("/messages/copy"))) {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                code = 201;
                out = sent(path.endsWith("/copy") ? 77 : 78, "");
            } else if (method.equals("POST") && path.endsWith("/messages")) {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                Matcher m = ATTACH.matcher(body);
                String files = "";
                if (m.find()) {
                    UUID id = UUID.fromString(m.group(1));
                    files = id.equals(KNOWN) ? file(KNOWN, "DOCUMENT", "known.pdf", "application/pdf", 5)
                            : file(id, lastKind, lastName, lastType, lastLength);
                }
                code = 201;
                out = sent(50, files);
            } else {
                CALLS.add(method + " " + ex.getRequestURI() + " " + body);
                code = 204;
                out = "";
            }
            byte[] bytes = raw != null ? raw : out.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", raw != null ? "application/pdf" : "application/json");
            ex.sendResponseHeaders(code, code == 204 ? -1 : bytes.length);
            if (code != 204) ex.getResponseBody().write(bytes);
            ex.close();
        });
        APP.start();
    }

    static String file(UUID id, String kind, String name, String type, long size) {
        return "{\"fileId\":\"" + id + "\",\"kind\":\"" + kind + "\",\"fileName\":\"" + name + "\",\"contentType\":\""
                + type + "\",\"sizeBytes\":" + size + ",\"durationSec\":" + ("VOICE".equals(kind) ? 7 : "null") + "}";
    }

    static String poll(boolean closed) {
        return "{\"id\":\"" + UUID.randomUUID() + "\",\"question\":\"Q\",\"multiple\":false,\"anonymous\":true,"
                + "\"closed\":" + closed + ",\"voters\":0,\"options\":[{\"text\":\"a\",\"votes\":0},"
                + "{\"text\":\"b\",\"votes\":0}]}";
    }

    static String sent(int seq, String file) {
        return "{\"messageId\":\"" + UUID.randomUUID() + "\",\"chatId\":\"" + CHAT + "\",\"chatSeq\":" + seq
                + ",\"createdAt\":\"2026-12-31T10:00:00Z\",\"replyMarkup\":null,\"editedAt\":null,\"attachments\":["
                + file + "]}";
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spiritus.app.url", () -> "http://127.0.0.1:" + APP.getAddress().getPort());
        r.add("spiritus.app.internal-secret", () -> SECRET);
    }

    @AfterAll
    static void stop() {
        // заглушка общая для класса-наследников в одной JVM: не останавливаем (контекст Spring кешируется)
    }

    @Autowired RateLimiter limiter;

    @BeforeEach
    void resetStub() {
        limiter.reset();
        CALLS.clear();
        urlError = null;
        pollStopError = false;
        lastKind = "IMAGE";
        lastName = "a.png";
        lastType = "image/png";
        lastLength = 3;
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", CHAT, BOT);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", CHAT, HUMAN);
    }

    ResultActions call(String method, String body) throws Exception {
        return mvc.perform(post("/bot" + TOKEN + "/" + method).contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
