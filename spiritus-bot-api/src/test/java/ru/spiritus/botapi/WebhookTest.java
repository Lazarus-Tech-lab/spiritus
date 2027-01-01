package ru.spiritus.botapi;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockPart;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = {
        "spiritus.bot-api.webhook.backoff-initial-ms=50",
        "spiritus.bot-api.webhook.backoff-max-ms=200",
        "spiritus.bot-api.webhook.timeout-ms=3000"})
class WebhookTest extends AbstractBotApiTest {
    private static final String PASS = "changeit";

    /** Принятый запрос тестового получателя. */
    record Hit(String body, String secret) {}

    /** Тестовый получатель webhook (http или https), статусы берёт из очереди ответов. */
    static final class Receiver {
        final List<Hit> hits = new CopyOnWriteArrayList<>();
        final List<Integer> statuses = new CopyOnWriteArrayList<>();
        volatile String redirectTo;
        HttpServer server;

        int status() {
            return statuses.isEmpty() ? 200 : statuses.remove(0);
        }

        void handle(HttpExchange ex) throws IOException {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            hits.add(new Hit(body, ex.getRequestHeaders().getFirst(WebhookDeliverer.SECRET_HEADER)));
            int code = status();
            if (redirectTo != null) {
                ex.getResponseHeaders().add("Location", redirectTo);
                code = 302;
            }
            ex.sendResponseHeaders(code, -1);
            try (OutputStream ignored = ex.getResponseBody()) {
                // пустое тело
            }
        }

        String url(String scheme) {
            return scheme + "://127.0.0.1:" + server.getAddress().getPort() + "/hook";
        }
    }

    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers() {
        servers.forEach(s -> s.stop(0));
    }

    private Receiver http() throws IOException {
        Receiver r = new Receiver();
        r.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        r.server.createContext("/", r::handle);
        r.server.start();
        servers.add(r.server);
        return r;
    }

    /** Самоподписанный сертификат (keytool из текущей JDK), пара: keystore + PEM. Ключи не коммитятся. */
    record Pki(Path keystore, String pem) {}

    private static Pki newPki(String alias) throws Exception {
        Path dir = Files.createTempDirectory("webhook-test");
        dir.toFile().deleteOnExit();
        Path ks = dir.resolve(alias + ".p12");
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=localhost", "-storetype", "PKCS12", "-keystore", ks.toString(),
                "-storepass", PASS, "-keypass", PASS).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), out);
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(ks)) {
            store.load(in, PASS.toCharArray());
        }
        String b64 = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
                .encodeToString(store.getCertificate(alias).getEncoded());
        ks.toFile().deleteOnExit();
        return new Pki(ks, "-----BEGIN CERTIFICATE-----\n" + b64 + "\n-----END CERTIFICATE-----\n");
    }

    private Receiver https(Pki pki) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(pki.keystore())) {
            store.load(in, PASS.toCharArray());
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(store, PASS.toCharArray());
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        Receiver r = new Receiver();
        HttpsServer s = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(ctx));
        s.createContext("/", r::handle);
        s.start();
        r.server = s;
        servers.add(s);
        return r;
    }

    private static String url(String method) {
        return "/bot" + TOKEN + "/" + method;
    }

    private ResultActions setWebhook(String body) throws Exception {
        return mvc.perform(post(url("setWebhook")).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions info() throws Exception {
        return mvc.perform(get(url("getWebhookInfo")));
    }

    private int pending() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM bot_updates", Integer.class);
    }

    private static boolean await(BooleanSupplier cond) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (cond.getAsBoolean()) return true;
            Thread.sleep(50);
        }
        return cond.getAsBoolean();
    }

    private String lastError() {
        return jdbc.queryForObject("SELECT webhook_last_error_message FROM bots WHERE user_id = ?", String.class, BOT);
    }

    // ---- настройки ----

    @Test
    void setInfoAndDeleteRoundTrip() throws Exception {
        info().andExpect(status().isOk()).andExpect(jsonPath("$.result.url").value(""))
                .andExpect(jsonPath("$.result.has_custom_certificate").value(false))
                .andExpect(jsonPath("$.result.pending_update_count").value(0));
        insertRaw(1, "message", Instant.now());
        setWebhook("{\"url\":\"http://127.0.0.1:1/h\",\"max_connections\":7,\"allowed_updates\":[\"message\"],\"secret_token\":\"a_b-1\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        info().andExpect(jsonPath("$.result.url").value("http://127.0.0.1:1/h"))
                .andExpect(jsonPath("$.result.max_connections").value(7))
                .andExpect(jsonPath("$.result.allowed_updates[0]").value("message"))
                .andExpect(jsonPath("$.result.pending_update_count").value(1))
                .andExpect(jsonPath("$.result.secret_token").doesNotExist());
        mvc.perform(post(url("deleteWebhook")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        info().andExpect(jsonPath("$.result.url").value(""));
        assertEquals(1, pending()); // без drop_pending_updates очередь остаётся
    }

    @Test
    void emptyUrlDeletesWebhook() throws Exception {
        setWebhook("{\"url\":\"http://127.0.0.1:1/h\"}").andExpect(status().isOk());
        setWebhook("{\"url\":\"\"}").andExpect(status().isOk());
        info().andExpect(jsonPath("$.result.url").value(""));
    }

    @Test
    void invalidParametersAre400() throws Exception {
        setWebhook("{\"url\":\"ftp://example.com/h\"}").andExpect(status().isBadRequest());
        setWebhook("{\"url\":\"not a url\"}").andExpect(status().isBadRequest());
        setWebhook("{\"url\":\"https://example.com/h\",\"secret_token\":\"bad token!\"}").andExpect(status().isBadRequest());
        setWebhook("{\"url\":\"https://example.com/h\",\"secret_token\":\"" + "a".repeat(257) + "\"}").andExpect(status().isBadRequest());
        setWebhook("{\"url\":\"https://example.com/h\",\"certificate\":\"garbage\"}").andExpect(status().isBadRequest());
        info().andExpect(jsonPath("$.result.url").value(""));
    }

    @Test
    void oversizedOrInvalidCertificatePartIs400() throws Exception {
        mvc.perform(multipart(url("setWebhook"))
                        .part(new MockPart("certificate", "c.pem", new byte[1_000_001]))
                        .param("url", "https://example.com/h"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart(url("setWebhook"))
                        .part(new MockPart("certificate", "c.pem", "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----".getBytes(StandardCharsets.UTF_8)))
                        .param("url", "https://example.com/h"))
                .andExpect(status().isBadRequest());
        info().andExpect(jsonPath("$.result.url").value(""));
    }

    @Test
    void setWebhookWithoutAllowedUpdatesKeepsPreviousList() throws Exception {
        setWebhook("{\"url\":\"http://127.0.0.1:1/h\",\"allowed_updates\":[\"message\"]}").andExpect(status().isOk());
        setWebhook("{\"url\":\"http://127.0.0.1:1/h2\"}").andExpect(status().isOk());
        info().andExpect(jsonPath("$.result.url").value("http://127.0.0.1:1/h2"))
                .andExpect(jsonPath("$.result.allowed_updates[0]").value("message"));
    }

    @Test
    void dropPendingUpdatesOnSetAndDelete() throws Exception {
        insertRaw(1, "message", Instant.now());
        setWebhook("{\"url\":\"http://127.0.0.1:1/h\",\"drop_pending_updates\":true}").andExpect(status().isOk());
        assertEquals(0, pending());
        insertRaw(2, "message", Instant.now());
        mvc.perform(post(url("deleteWebhook")).contentType(MediaType.APPLICATION_JSON).content("{\"drop_pending_updates\":true}"))
                .andExpect(status().isOk());
        assertEquals(0, pending());
    }

    @Test
    void getUpdatesConflictsWhileWebhookActive() throws Exception {
        setWebhook("{\"url\":\"http://127.0.0.1:1/h\"}").andExpect(status().isOk());
        mvc.perform(get(url("getUpdates"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error_code").value(409))
                .andExpect(jsonPath("$.description").value("Conflict: can't use getUpdates method while webhook is active; use deleteWebhook to delete the webhook first"));
        mvc.perform(post(url("deleteWebhook"))).andExpect(status().isOk());
        mvc.perform(get(url("getUpdates"))).andExpect(status().isOk());
    }

    // ---- доставка ----

    @Test
    void deliversUpdateWithSecretHeaderAndFiltersByAllowedUpdates() throws Exception {
        Receiver r = http();
        setWebhook("{\"url\":\"" + r.url("http") + "\",\"secret_token\":\"s3cret\",\"allowed_updates\":[\"message\"]}")
                .andExpect(status().isOk());
        insertRaw(5, "callback_query", Instant.now()); // не входит в allowed_updates: пропускается и удаляется
        deliver("message", messageEvent(1, "hello"));
        assertTrue(await(() -> !r.hits.isEmpty() && pending() == 0));
        assertEquals(1, r.hits.size());
        assertEquals("s3cret", r.hits.get(0).secret());
        assertTrue(r.hits.get(0).body().contains("\"text\":\"hello\""), r.hits.get(0).body());
    }

    @Test
    void retriesWithBackoffKeepingOrder() throws Exception {
        Receiver r = http();
        r.statuses.addAll(List.of(500, 200, 200));
        setWebhook("{\"url\":\"" + r.url("http") + "\"}").andExpect(status().isOk());
        deliver("message", messageEvent(1, "first"));
        deliver("message", messageEvent(2, "second"));
        assertTrue(await(() -> r.hits.size() >= 3 && pending() == 0), "hits=" + r.hits.size());
        assertTrue(r.hits.get(0).body().contains("first"));
        assertTrue(r.hits.get(1).body().contains("first"), "повтор того же обновления");
        assertTrue(r.hits.get(2).body().contains("second"));
        // ошибка зафиксирована и видна в getWebhookInfo, пока не очищена
        info().andExpect(jsonPath("$.result.last_error_message").value("Wrong response (500) from webhook"))
                .andExpect(jsonPath("$.result.last_error_date").isNumber());
    }

    @Test
    void redirectIsNotFollowed() throws Exception {
        Receiver target = http();
        Receiver r = http();
        r.redirectTo = target.url("http");
        setWebhook("{\"url\":\"" + r.url("http") + "\"}").andExpect(status().isOk());
        deliver("message", messageEvent(1, "x"));
        assertTrue(await(() -> lastError() != null));
        assertTrue(lastError().contains("302"), lastError());
        assertTrue(target.hits.isEmpty());
        assertEquals(1, pending());
    }

    @Test
    void selfSignedHttpsWorksOnlyWithPinnedCertificate() throws Exception {
        Pki pki = newPki("server");
        Receiver r = https(pki);
        // без certificate: системные CA, самоподписанный сервер отвергается
        setWebhook("{\"url\":\"" + r.url("https") + "\"}").andExpect(status().isOk());
        deliver("message", messageEvent(1, "tls"));
        assertTrue(await(() -> lastError() != null));
        assertTrue(lastError().contains("SSL"), lastError());
        assertTrue(r.hits.isEmpty());

        // с certificate (multipart-файл): доставка проходит
        mvc.perform(multipart(url("setWebhook"))
                        .part(new MockPart("certificate", "cert.pem", pki.pem().getBytes(StandardCharsets.UTF_8)))
                        .param("url", r.url("https")))
                .andExpect(status().isOk());
        info().andExpect(jsonPath("$.result.has_custom_certificate").value(true));
        assertTrue(await(() -> r.hits.size() == 1 && pending() == 0), "hits=" + r.hits.size());
    }

    @Test
    void certificateAsPemStringAndForeignCertificateRejected() throws Exception {
        Pki pki = newPki("server");
        Pki foreign = newPki("other");
        Receiver r = https(pki);
        setWebhook(json.createObjectNode().put("url", r.url("https")).put("certificate", foreign.pem()).toString())
                .andExpect(status().isOk());
        deliver("message", messageEvent(1, "tls"));
        assertTrue(await(() -> lastError() != null));
        assertTrue(lastError().contains("SSL"), lastError());
        assertTrue(r.hits.isEmpty());

        setWebhook(json.createObjectNode().put("url", r.url("https")).put("certificate", pki.pem()).toString())
                .andExpect(status().isOk());
        assertTrue(await(() -> r.hits.size() == 1 && pending() == 0), "hits=" + r.hits.size());
    }

    @Test
    void revokedBotStopsReceiving() throws Exception {
        Receiver r = http();
        setWebhook("{\"url\":\"" + r.url("http") + "\"}").andExpect(status().isOk());
        jdbc.update("UPDATE bots SET revoked_at = ? WHERE user_id = ?", Timestamp.from(Instant.now()), BOT);
        deliver("message", messageEvent(1, "x"));
        Thread.sleep(500);
        assertTrue(r.hits.isEmpty());
        assertFalse(store.botsWithPendingWebhook().contains(BOT));
        assertEquals(1, pending());
    }

    @Test
    void messageReactionIsNotDeliveredWithoutExplicitAllowedUpdates() throws Exception {
        Receiver r = http();
        setWebhook("{\"url\":\"" + r.url("http") + "\"}").andExpect(status().isOk());
        insertRaw(5, "message_reaction", Instant.now()); // без явного allowed_updates: пропускается и удаляется
        deliver("message", messageEvent(1, "hello"));
        assertTrue(await(() -> !r.hits.isEmpty() && pending() == 0));
        assertEquals(1, r.hits.size());
        assertTrue(r.hits.get(0).body().contains("\"text\":\"hello\""), r.hits.get(0).body());

        Receiver r2 = http();
        setWebhook("{\"url\":\"" + r2.url("http") + "\",\"allowed_updates\":[\"message_reaction\"]}").andExpect(status().isOk());
        insertRaw(6, "message_reaction", Instant.now());
        deliver("message", messageEvent(2, "filtered")); // будит доставку; message не входит в allowed_updates
        assertTrue(await(() -> !r2.hits.isEmpty() && pending() == 0));
        assertEquals(1, r2.hits.size());
    }

    @Test
    void chatMemberIsNotDeliveredWithoutExplicitAllowedUpdates() throws Exception {
        Receiver r = http();
        setWebhook("{\"url\":\"" + r.url("http") + "\"}").andExpect(status().isOk());
        insertRaw(5, "chat_member", Instant.now());
        deliver("message", messageEvent(1, "hello"));
        assertTrue(await(() -> !r.hits.isEmpty() && pending() == 0));
        assertEquals(1, r.hits.size());

        Receiver r2 = http();
        setWebhook("{\"url\":\"" + r2.url("http") + "\",\"allowed_updates\":[\"chat_member\"]}").andExpect(status().isOk());
        insertRaw(6, "chat_member", Instant.now());
        deliver("message", messageEvent(2, "filtered"));
        assertTrue(await(() -> !r2.hits.isEmpty() && pending() == 0));
        assertEquals(1, r2.hits.size());
    }
}
