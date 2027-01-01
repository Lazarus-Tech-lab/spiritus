package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.async.DeferredResult;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Диспетчер {@code /bot<token>/<method>} (GET/POST; json, form-urlencoded, multipart). Список методов — docs/BOT_API.md. */
@RestController
public class BotApiController {
    /** Методы, которые Spiritus принимает и ничего не делает: клиентские библиотеки вызывают их на старте. */
    public static final Set<String> NOOP_METHODS = Set.of("logout", "close", "setmycommands",
            "deletemycommands", "setmyname", "setmydescription", "setmyshortdescription", "setchatmenubutton",
            "setmydefaultadministratorrights", "sendchataction");
    static final int MAX_LIMIT = 100;
    static final int MAX_TIMEOUT = 50;
    static final String UNKNOWN_METHOD = "Not Found: method not supported by Spiritus";

    private final BotStore store;
    private final LongPollHub hub;
    private final AnswerPublisher answers;
    private final WebhookDeliverer webhooks;
    private final ObjectMapper json;
    private final AppClient app;
    private final RateLimiter limiter;

    public BotApiController(BotStore store, LongPollHub hub, AnswerPublisher answers, WebhookDeliverer webhooks,
                            ObjectMapper json, AppClient app, RateLimiter limiter) {
        this.app = app;
        this.limiter = limiter;
        this.store = store;
        this.hub = hub;
        this.answers = answers;
        this.webhooks = webhooks;
        this.json = json;
    }

    /** Возвращает ResponseEntity или DeferredResult (long polling) — выбор по фактическому типу значения. */
    @RequestMapping(value = "/bot{token}/{method}", method = {RequestMethod.GET, RequestMethod.POST})
    public Object handle(@PathVariable String token, @PathVariable String method, HttpServletRequest req) {
        try {
            BotStore.BotInfo bot = store.authenticate(token)
                    .orElseThrow(() -> new BotApiException(401, "Unauthorized"));
            String m = method.toLowerCase(Locale.ROOT);
            if (NOOP_METHODS.contains(m)) return ok(json.getNodeFactory().booleanNode(true));
            return switch (m) {
                case "getme" -> ok(getMe(bot));
                case "setwebhook" -> ok(setWebhook(bot, Params.of(req, json), req));
                case "deletewebhook" -> ok(deleteWebhook(bot, Params.of(req, json)));
                case "getwebhookinfo" -> ok(webhookInfo(bot));
                case "getupdates" -> getUpdates(bot, Params.of(req, json));
                case "sendmessage" -> ok(sendMessage(bot, Params.of(req, json)));
                case "answercallbackquery" -> ok(answerCallback(bot, Params.of(req, json)));
                case "answerinlinequery" -> ok(answerInline(bot, Params.of(req, json)));
                default -> throw new BotApiException(404, UNKNOWN_METHOD);
            };
        } catch (BotApiException e) {
            return error(e);
        }
    }

    /** Файлы ботов (/file/bot<token>/...) появятся вместе с getFile; пока — единый ответ «не поддерживается». */
    @RequestMapping(value = "/file/bot{token}/**", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Object> file(@PathVariable String token) {
        return error(store.authenticate(token).isPresent()
                ? new BotApiException(404, UNKNOWN_METHOD) : new BotApiException(401, "Unauthorized"));
    }

    private JsonNode getMe(BotStore.BotInfo bot) {
        ObjectNode n = json.createObjectNode();
        n.put("id", bot.tgNum());
        n.put("is_bot", true);
        n.put("first_name", bot.displayName());
        n.put("username", bot.username());
        n.put("can_join_groups", bot.canJoinGroups());
        n.put("can_read_all_group_messages", !bot.privacyMode());
        n.put("supports_inline_queries", bot.inlineEnabled());
        return n;
    }

    // ---- webhook (#713) ----

    static final Pattern SECRET = Pattern.compile("[A-Za-z0-9_-]{1,256}");

    private JsonNode setWebhook(BotStore.BotInfo bot, Params p, HttpServletRequest req) {
        String url = p.text("url");
        if (url == null || url.isBlank()) return deleteWebhook(bot, p);
        url = url.trim();
        try {
            URI u = new URI(url);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http") || u.getHost() == null) {
                throw BotApiException.badRequest("bad webhook: unsupported URL; only http and https with a host are allowed");
            }
        } catch (URISyntaxException e) {
            throw BotApiException.badRequest("bad webhook: invalid URL");
        }
        String secret = p.text("secret_token");
        if (secret != null && !SECRET.matcher(secret).matches()) {
            throw BotApiException.badRequest("secret token contains unallowed characters or has wrong length (1-256, A-Z, a-z, 0-9, _ and -)");
        }
        String pem = Params.partText(req, "certificate");
        if (pem == null) pem = p.text("certificate");
        if (pem != null && pem.isBlank()) pem = null;
        if (pem != null) {
            try {
                WebhookTls.parsePem(pem);
            } catch (IllegalArgumentException e) {
                throw BotApiException.badRequest("bad webhook: invalid certificate (PEM expected)");
            }
        }
        Long maxRaw = p.longValue("max_connections");
        int max = maxRaw == null ? 40 : (int) Math.max(1, Math.min(100, maxRaw));
        JsonNode allowedRaw = p.node("allowed_updates");
        // без allowed_updates сохраняется прежний список (как в Telegram)
        String allowed = allowedRaw == null ? store.webhook(bot.userId()).map(BotStore.Webhook::allowedUpdates).orElse(null) : null;
        if (allowedRaw != null) {
            if (!allowedRaw.isArray()) throw BotApiException.badRequest("allowed_updates must be an array of strings");
            for (JsonNode t : allowedRaw) {
                if (!t.isTextual()) throw BotApiException.badRequest("allowed_updates must be an array of strings");
            }
            if (!allowedRaw.isEmpty()) allowed = allowedRaw.toString();
        }
        if (p.bool("drop_pending_updates")) store.deleteAllUpdates(bot.userId());
        store.saveWebhook(bot.userId(), url, secret, pem, max, allowed);
        webhooks.reset(bot.userId());
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode deleteWebhook(BotStore.BotInfo bot, Params p) {
        store.clearWebhook(bot.userId());
        if (p.bool("drop_pending_updates")) store.deleteAllUpdates(bot.userId());
        webhooks.reset(bot.userId());
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode webhookInfo(BotStore.BotInfo bot) {
        BotStore.Webhook wh = store.webhook(bot.userId()).orElse(null);
        ObjectNode n = json.createObjectNode();
        boolean active = wh != null && wh.url() != null && !wh.url().isBlank();
        n.put("url", active ? wh.url() : "");
        n.put("has_custom_certificate", active && wh.certificate() != null && !wh.certificate().isBlank());
        n.put("pending_update_count", store.pendingCount(bot.userId()));
        if (active) {
            n.put("max_connections", wh.maxConnections());
            if (wh.allowedUpdates() != null) n.set("allowed_updates", json.valueToTree(parseTypes(wh.allowedUpdates())));
            if (wh.lastErrorAt() != null) {
                n.put("last_error_date", wh.lastErrorAt().getEpochSecond());
                n.put("last_error_message", wh.lastErrorMessage());
            }
        }
        return n;
    }

    // ---- getUpdates ----

    private Object getUpdates(BotStore.BotInfo bot, Params p) {
        if (bot.webhookUrl() != null && !bot.webhookUrl().isBlank()) {
            throw new BotApiException(409, "Conflict: can't use getUpdates method while webhook is active; use deleteWebhook to delete the webhook first");
        }
        Long offset = p.longValue("offset");
        long limitRaw = p.longValue("limit") == null ? MAX_LIMIT : p.longValue("limit");
        long timeoutRaw = p.longValue("timeout") == null ? 0 : p.longValue("timeout");
        int limit = (int) Math.max(1, Math.min(MAX_LIMIT, limitRaw));
        int timeout = (int) Math.max(0, Math.min(MAX_TIMEOUT, timeoutRaw));
        List<String> allowed = allowedUpdates(bot, p);

        if (offset != null && offset > 0) store.acknowledge(bot.userId(), offset);
        long from = offset != null && offset > 0 ? offset : 0;

        List<BotStore.StoredUpdate> first = store.fetch(bot.userId(), from, limit, allowed);
        if (!first.isEmpty() || timeout == 0) return ok(updatesArray(first));

        DeferredResult<ResponseEntity<Object>> result = new DeferredResult<>(timeout * 1000L);
        LongPollHub.Waiter waiter = () -> {
            if (result.isSetOrExpired()) return true;
            List<BotStore.StoredUpdate> found = store.fetch(bot.userId(), from, limit, allowed);
            if (found.isEmpty()) return false;
            result.setResult(ok(updatesArray(found)));
            return true;
        };
        result.onTimeout(() -> result.setResult(ok(json.createArrayNode())));
        result.onCompletion(() -> hub.remove(bot.userId(), waiter));
        hub.register(bot.userId(), waiter);
        waiter.getAsBoolean(); // обновление могло прийти между первым запросом и регистрацией
        return result;
    }

    /** allowed_updates: явный список запоминается (пустой — «все типы»), иначе берётся сохранённый. */
    private List<String> allowedUpdates(BotStore.BotInfo bot, Params p) {
        JsonNode raw = p.node("allowed_updates");
        if (raw == null) return parseTypes(bot.allowedUpdates());
        if (!raw.isArray()) throw BotApiException.badRequest("allowed_updates must be an array of strings");
        List<String> types = new ArrayList<>();
        for (JsonNode t : raw) {
            if (!t.isTextual()) throw BotApiException.badRequest("allowed_updates must be an array of strings");
            types.add(t.asText());
        }
        store.saveAllowedUpdates(bot.userId(), types.isEmpty() ? null : raw.toString());
        return types;
    }

    private List<String> parseTypes(String stored) {
        if (stored == null || stored.isBlank()) return List.of();
        try {
            List<String> types = new ArrayList<>();
            json.readTree(stored).forEach(t -> types.add(t.asText()));
            return types;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return List.of();
        }
    }

    private ArrayNode updatesArray(List<BotStore.StoredUpdate> list) {
        ArrayNode arr = json.createArrayNode();
        for (BotStore.StoredUpdate u : list) {
            try {
                arr.add(json.readTree(u.payload()));
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                // битый payload пропускаем: он не должен блокировать очередь бота
            }
        }
        return arr;
    }

    // ---- sendMessage (#714): только текст; права и события — в spiritus-app ----

    private JsonNode sendMessage(BotStore.BotInfo bot, Params p) {
        Long chatNum = p.longValue("chat_id");
        if (chatNum == null) throw BotApiException.badRequest("chat_id is empty");
        String text = p.text("text");
        if (text == null || text.isBlank()) throw BotApiException.badRequest("message text is empty");
        BotStore.ChatRef chat = store.chatByTgId(chatNum).orElseThrow(() -> BotApiException.badRequest("chat not found"));
        String type = UpdateMapper.chatType(chat.type());
        throttle(bot, chat.id(), type == null || "private".equals(type));
        AppClient.Sent sent = app.sendMessage(bot.userId(), chat.id(), text);
        ObjectNode m = json.createObjectNode();
        m.put("message_id", sent.chatSeq());
        ObjectNode from = m.putObject("from");
        from.put("id", bot.tgNum());
        from.put("is_bot", true);
        from.put("first_name", bot.displayName());
        from.put("username", bot.username());
        ObjectNode c = m.putObject("chat");
        c.put("id", chat.tgNum());
        c.put("type", type == null ? "private" : type);
        m.put("date", sent.createdAt() == null ? java.time.Instant.now().getEpochSecond() : sent.createdAt().getEpochSecond());
        m.put("text", text);
        return m;
    }

    /** 429 с retry_after; chatId == null — лимит только на бота. */
    private void throttle(BotStore.BotInfo bot, UUID chatId, boolean privateChat) {
        int wait = limiter.acquire(bot.userId(), chatId, privateChat);
        if (wait > 0) {
            throw new BotApiException(429, "Too Many Requests: retry after " + wait, Map.of("retry_after", wait));
        }
    }

    // ---- ответы на callback / inline ----

    private JsonNode answerCallback(BotStore.BotInfo bot, Params p) {
        throttle(bot, null, false);
        UUID id = queryId(p.text("callback_query_id"));
        answers.callback(new AnswerPublisher.CallbackAnswer(id, p.text("text"), p.bool("show_alert"), p.text("url")));
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode answerInline(BotStore.BotInfo bot, Params p) {
        throttle(bot, null, false);
        UUID id = queryId(p.text("inline_query_id"));
        JsonNode results = p.node("results");
        if (results == null || !results.isArray()) throw BotApiException.badRequest("results must be an array");
        Long cache = p.longValue("cache_time");
        answers.inline(new AnswerPublisher.InlineAnswer(id, AnswerPublisher.convertResults(results),
                cache == null ? null : (int) Math.max(0, Math.min(cache, Integer.MAX_VALUE)),
                p.bool("is_personal"), p.text("next_offset"), AnswerPublisher.switchPm(json, p)));
        return json.getNodeFactory().booleanNode(true);
    }

    private static UUID queryId(String raw) {
        try {
            if (raw != null) return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException ignored) {
            // падаем ниже
        }
        throw BotApiException.badRequest("query is too old and response timeout expired or query ID is invalid");
    }

    // ---- ответы ----

    private ResponseEntity<Object> ok(JsonNode result) {
        ObjectNode n = json.createObjectNode();
        n.put("ok", true);
        n.set("result", result);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(n);
    }

    private ResponseEntity<Object> error(BotApiException e) {
        ObjectNode n = json.createObjectNode();
        n.put("ok", false);
        n.put("error_code", e.code());
        n.put("description", e.getMessage());
        if (e.parameters() != null) n.set("parameters", json.valueToTree(Map.copyOf(e.parameters())));
        return ResponseEntity.status(HttpStatus.valueOf(e.code())).contentType(MediaType.APPLICATION_JSON).body(n);
    }
}
