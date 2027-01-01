package ru.spiritus.botapi;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Push-доставка bot_updates на webhook бота. Последовательно по боту (порядок update_id важнее параллелизма;
 * {@code max_connections} хранится, но параллельность не реализована). 2xx — запись удаляется; иначе ошибка в
 * {@code bots.webhook_last_error_*} и повтор с экспоненциальной паузой. Редиректы не следуем.
 */
@Component
public class WebhookDeliverer {
    private static final Logger log = LoggerFactory.getLogger(WebhookDeliverer.class);
    static final String SECRET_HEADER = "X-Telegram-Bot-Api-Secret-Token";
    private static final int MAX_ERROR = 256;
    private static final ObjectMapper JSON = new ObjectMapper();

    private record Cached(String pem, HttpClient client) {}

    private final BotStore store;
    private final long timeoutMs;
    private final long backoffInitialMs;
    private final long backoffMaxMs;
    private final ScheduledExecutorService pool = Executors.newScheduledThreadPool(4, r -> {
        Thread t = new Thread(r, "bot-webhook");
        t.setDaemon(true);
        return t;
    });
    private final Set<UUID> inflight = ConcurrentHashMap.newKeySet();
    private final Set<UUID> rerun = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Instant> nextAttempt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> delays = new ConcurrentHashMap<>();
    private final Map<UUID, Cached> clients = new ConcurrentHashMap<>();
    private volatile HttpClient defaultClient;

    public WebhookDeliverer(BotStore store,
                            @Value("${spiritus.bot-api.webhook.timeout-ms:10000}") long timeoutMs,
                            @Value("${spiritus.bot-api.webhook.backoff-initial-ms:1000}") long backoffInitialMs,
                            @Value("${spiritus.bot-api.webhook.backoff-max-ms:60000}") long backoffMaxMs) {
        this.store = store;
        this.timeoutMs = timeoutMs;
        this.backoffInitialMs = backoffInitialMs;
        this.backoffMaxMs = backoffMaxMs;
    }

    @PreDestroy
    void stop() {
        pool.shutdownNow();
    }

    /** Пробуждение: новое обновление / новый webhook. Ничего не бросает. */
    public void wake(UUID botUserId) {
        try {
            if (!inflight.add(botUserId)) {
                rerun.add(botUserId); // событие пришло во время доставки: после неё проверим очередь ещё раз
                return;
            }
            pool.execute(() -> {
                try {
                    drain(botUserId);
                } catch (RuntimeException e) {
                    log.warn("webhook delivery failed for bot {}: {}", botUserId, e.getMessage());
                } finally {
                    inflight.remove(botUserId);
                    if (rerun.remove(botUserId)) wake(botUserId);
                }
            });
        } catch (RuntimeException e) {
            inflight.remove(botUserId);
            log.warn("webhook wake failed: {}", e.getMessage());
        }
    }

    /** Новый или изменённый webhook: сбрасывает бэкофф и будит доставку. */
    public void reset(UUID botUserId) {
        nextAttempt.remove(botUserId);
        delays.remove(botUserId);
        clients.remove(botUserId);
        wake(botUserId);
    }

    /** Подхват после рестарта и по истечении бэкоффа. */
    @Scheduled(fixedDelayString = "${spiritus.bot-api.webhook.sweep-interval-ms:5000}", initialDelay = 10_000)
    public void sweep() {
        try {
            for (UUID id : store.botsWithPendingWebhook()) wake(id);
        } catch (RuntimeException e) {
            log.warn("webhook sweep failed: {}", e.getMessage());
        }
    }

    /** Отдаёт очередь бота, пока не опустеет или не случится ошибка. */
    private void drain(UUID botId) {
        Instant retryAt = nextAttempt.get(botId);
        if (retryAt != null && Instant.now().isBefore(retryAt)) return;
        Optional<BotStore.Webhook> first = store.webhook(botId);
        if (first.isEmpty() || first.get().url() == null || first.get().url().isBlank()) {
            nextAttempt.remove(botId);
            delays.remove(botId);
            return;
        }
        if (!store.claimWebhook(botId, Instant.now(), Instant.now().plusMillis(timeoutMs * 3 + 5_000))) return;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                BotStore.Webhook cur = store.webhook(botId).orElse(null);
                if (cur == null || cur.url() == null || cur.url().isBlank()) return;
                Optional<BotStore.StoredUpdate> next = store.firstUpdate(botId);
                if (next.isEmpty()) return;
                BotStore.StoredUpdate u = next.get();
                if (!allowed(cur, u.type())) {
                    store.deleteUpdate(botId, u.updateId());
                    continue;
                }
                store.extendWebhook(botId, Instant.now().plusMillis(timeoutMs * 3 + 5_000));
                String error = post(cur, u);
                if (error == null) {
                    store.deleteUpdate(botId, u.updateId());
                    nextAttempt.remove(botId);
                    delays.remove(botId);
                } else {
                    store.recordWebhookError(botId, Instant.now(), error);
                    long d = delays.merge(botId, backoffInitialMs, (old, ignored) -> Math.min(backoffMaxMs, old * 2));
                    nextAttempt.put(botId, Instant.now().plusMillis(d));
                    schedule(botId, d);
                    return;
                }
            }
        } finally {
            store.releaseWebhook(botId);
        }
    }

    private void schedule(UUID botId, long delayMs) {
        try {
            pool.schedule(() -> wake(botId), delayMs + 5, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // пул остановлен — подхватит sweep
        }
    }

    private static boolean allowed(BotStore.Webhook wh, String type) {
        boolean byDefault = !UpdateMapper.EXCLUDED_BY_DEFAULT.contains(type); // #749: message_reaction — только явно
        if (wh.allowedUpdates() == null || wh.allowedUpdates().isBlank()) return byDefault;
        try {
            List<String> types = new ArrayList<>();
            JSON.readTree(wh.allowedUpdates()).forEach(t -> types.add(t.asText()));
            return types.isEmpty() ? byDefault : types.contains(type);
        } catch (JsonProcessingException e) {
            return byDefault;
        }
    }

    /** null — успех, иначе короткое описание ошибки (без секретов). */
    private String post(BotStore.Webhook wh, BotStore.StoredUpdate u) {
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(wh.url()))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(u.payload(), StandardCharsets.UTF_8));
            if (wh.secret() != null && !wh.secret().isBlank()) rb.header(SECRET_HEADER, wh.secret());
            HttpResponse<Void> resp = client(wh).send(rb.build(), HttpResponse.BodyHandlers.discarding());
            int code = resp.statusCode();
            if (code >= 200 && code < 300) return null;
            if (code >= 300 && code < 400) return trim("Wrong response (" + code + ") from webhook: redirects are not followed");
            return trim("Wrong response (" + code + ") from webhook");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Delivery interrupted";
        } catch (IOException e) {
            for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
                if (t instanceof SSLException || t instanceof CertificateException) {
                    return trim("SSL error: " + t.getMessage());
                }
            }
            if (e instanceof HttpTimeoutException) return "Connection timed out";
            return trim("Connection error: " + e.getClass().getSimpleName());
        } catch (RuntimeException | GeneralSecurityException e) {
            return trim("Bad webhook: " + e.getMessage());
        }
    }

    private static String trim(String s) {
        return s.length() <= MAX_ERROR ? s : s.substring(0, MAX_ERROR);
    }

    private HttpClient client(BotStore.Webhook wh) throws GeneralSecurityException {
        String pem = wh.certificate();
        if (pem == null || pem.isBlank()) {
            clients.remove(wh.botUserId());
            if (defaultClient == null) defaultClient = build(null);
            return defaultClient;
        }
        Cached c = clients.get(wh.botUserId());
        if (c == null || !c.pem().equals(pem)) {
            c = new Cached(pem, build(WebhookTls.parsePem(pem)));
            clients.put(wh.botUserId(), c);
        }
        return c.client();
    }

    private HttpClient build(X509Certificate pinned) throws GeneralSecurityException {
        HttpClient.Builder b = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(timeoutMs));
        if (pinned != null) b.sslContext(WebhookTls.pinnedContext(pinned));
        return b.build();
    }
}
