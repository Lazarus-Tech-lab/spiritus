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
    public static final Set<String> NOOP_METHODS = Set.of("setchatmenubutton", "setmydefaultadministratorrights");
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
    private final UpdateMapper mapper;

    public BotApiController(BotStore store, LongPollHub hub, AnswerPublisher answers, WebhookDeliverer webhooks,
                            ObjectMapper json, AppClient app, RateLimiter limiter, UpdateMapper mapper) {
        this.mapper = mapper;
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
                case "logout" -> ok(logOut(bot));
                case "close" -> ok(close(bot));
                case "setmyname" -> ok(setProfile(bot, Params.of(req, json), "name", 64));
                case "setmydescription" -> ok(setProfile(bot, Params.of(req, json), "description", 512));
                case "setmyshortdescription" -> ok(setProfile(bot, Params.of(req, json), "short_description", 120));
                case "getmyname" -> ok(getProfile(bot, Params.of(req, json), "name"));
                case "getmydescription" -> ok(getProfile(bot, Params.of(req, json), "description"));
                case "getmyshortdescription" -> ok(getProfile(bot, Params.of(req, json), "short_description"));
                case "getme" -> ok(getMe(bot));
                case "setwebhook" -> ok(setWebhook(bot, Params.of(req, json), req));
                case "deletewebhook" -> ok(deleteWebhook(bot, Params.of(req, json)));
                case "getwebhookinfo" -> ok(webhookInfo(bot));
                case "getupdates" -> getUpdates(bot, Params.of(req, json));
                case "sendmessage" -> ok(sendMessage(bot, Params.of(req, json)));
                case "sendphoto" -> ok(sendMedia(bot, Params.of(req, json), req, "photo", "IMAGE", false));
                case "sendmediagroup" -> ok(sendMediaGroup(bot, Params.of(req, json), req));
                case "senddocument" -> ok(sendMedia(bot, Params.of(req, json), req, "document", "DOCUMENT", false));
                case "sendvoice" -> ok(sendMedia(bot, Params.of(req, json), req, "voice", "VOICE", false));
                case "sendvideo" -> ok(sendMedia(bot, Params.of(req, json), req, "video", "VIDEO", false));
                case "sendaudio" -> ok(sendMedia(bot, Params.of(req, json), req, "audio", "AUDIO", false));
                case "sendsticker" -> ok(sendMedia(bot, Params.of(req, json), req, "sticker", "IMAGE", true));
                case "getfile" -> ok(getFile(bot, Params.of(req, json)));
                case "forwardmessage" -> ok(forwardMessage(bot, Params.of(req, json)));
                case "copymessage" -> ok(copyMessage(bot, Params.of(req, json)));
                case "editmessagetext" -> ok(editMessage(bot, Params.of(req, json), false));
                case "editmessagereplymarkup" -> ok(editMessage(bot, Params.of(req, json), true));
                case "deletemessage" -> ok(deleteMessage(bot, Params.of(req, json)));
                case "sendpoll" -> ok(sendPoll(bot, Params.of(req, json)));
                case "stoppoll" -> ok(stopPoll(bot, Params.of(req, json)));
                case "setmessagereaction" -> ok(setMessageReaction(bot, Params.of(req, json)));
                case "sendchataction" -> ok(chatAction(bot, Params.of(req, json)));
                case "setmycommands" -> ok(setCommands(bot, Params.of(req, json)));
                case "getmycommands" -> ok(getCommands(bot, Params.of(req, json)));
                case "deletemycommands" -> ok(deleteCommands(bot, Params.of(req, json)));
                case "getchat" -> ok(getChat(bot, Params.of(req, json)));
                case "getchatmember" -> ok(getChatMember(bot, Params.of(req, json)));
                case "getchatadministrators" -> ok(getChatAdministrators(bot, Params.of(req, json)));
                case "getchatmembercount" -> ok(getChatMemberCount(bot, Params.of(req, json)));
                case "banchatmember" -> ok(banChatMember(bot, Params.of(req, json)));
                case "unbanchatmember" -> ok(unbanChatMember(bot, Params.of(req, json)));
                case "restrictchatmember" -> ok(restrictChatMember(bot, Params.of(req, json)));
                case "pinchatmessage" -> ok(pinChatMessage(bot, Params.of(req, json)));
                case "unpinchatmessage" -> ok(unpinChatMessage(bot, Params.of(req, json), false));
                case "unpinallchatmessages" -> ok(unpinChatMessage(bot, Params.of(req, json), true));
                case "answercallbackquery" -> ok(answerCallback(bot, Params.of(req, json)));
                case "answerinlinequery" -> ok(answerInline(bot, Params.of(req, json)));
                default -> throw new BotApiException(404, UNKNOWN_METHOD);
            };
        } catch (BotApiException e) {
            return error(e);
        }
    }

    /** GET /file/bot<token>/<file_path>: file_path из getFile — «<file_id>/<имя>»; чужой файл — 400 wrong file_id. */
    @RequestMapping(value = "/file/bot{token}/**", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Object> file(@PathVariable String token, HttpServletRequest req) {
        try {
            BotStore.BotInfo bot = store.authenticate(token).orElseThrow(() -> new BotApiException(401, "Unauthorized"));
            String prefix = "/file/bot" + token + "/";
            // #736: путь может прийти percent-encoded (python-telegram-bot кодирует «:» токена как %3A) — сверяем декодированный.
            String uri = org.springframework.web.util.UriUtils.decode(req.getRequestURI(), java.nio.charset.StandardCharsets.UTF_8);
            int at = uri.indexOf(prefix);
            String rest = at < 0 ? "" : uri.substring(at + prefix.length());
            int slash = rest.indexOf('/');
            UUID id;
            try {
                id = UUID.fromString(slash < 0 ? rest : rest.substring(0, slash));
            } catch (IllegalArgumentException e) {
                throw BotApiException.badRequest("wrong file_id");
            }
            AppClient.FileContent c = app.fileContent(bot.userId(), id);
            MediaType type;
            try {
                type = MediaType.parseMediaType(c.contentType());
            } catch (RuntimeException e) {
                type = MediaType.APPLICATION_OCTET_STREAM;
            }
            return ResponseEntity.ok().contentType(type).contentLength(c.body().length).body(c.body());
        } catch (BotApiException e) {
            return error(e);
        }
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

    // ---- logOut / close (#735) ----

    /** Снимает webhook (очередь обновлений сохраняется), сбрасывает бэкофф и завершает ждущие getUpdates. */
    private JsonNode logOut(BotStore.BotInfo bot) {
        store.clearWebhook(bot.userId());
        webhooks.reset(bot.userId());
        hub.releaseAll(bot.userId());
        return json.getNodeFactory().booleanNode(true);
    }

    /** Завершает getUpdates и сбрасывает состояние доставки; webhook остаётся. */
    private JsonNode close(BotStore.BotInfo bot) {
        webhooks.reset(bot.userId());
        hub.releaseAll(bot.userId());
        return json.getNodeFactory().booleanNode(true);
    }

    // ---- имя и описания бота (#735) ----

    private JsonNode setProfile(BotStore.BotInfo bot, Params p, String field, int max) {
        String value = p.text(field);
        String lang = language(p);
        if (field.equals("name") && value != null && value.isBlank()) {
            throw BotApiException.badRequest("bot name must not be empty");
        }
        if (value != null && value.codePointCount(0, value.length()) > max) {
            throw BotApiException.badRequest("" + field.replace('_', ' ') + " is too long (max " + max + " characters)");
        }
        if (lang != null) return json.getNodeFactory().booleanNode(true); // локализаций в Spiritus нет
        throttle(bot, null, false);
        app.setProfile(bot.userId(), field, value == null ? "" : value);
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode getProfile(BotStore.BotInfo bot, Params p, String field) {
        AppClient.Profile profile = app.getProfile(bot.userId());
        String value = switch (field) {
            case "name" -> profile.name();
            case "description" -> profile.description();
            default -> profile.shortDescription();
        };
        ObjectNode n = json.createObjectNode();
        n.put(field, value == null ? "" : value);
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
        LongPollHub.Waiter waiter = new LongPollHub.Waiter() {
            @Override
            public boolean getAsBoolean() {
                if (result.isSetOrExpired()) return true;
                List<BotStore.StoredUpdate> found = store.fetch(bot.userId(), from, limit, allowed);
                if (found.isEmpty()) return false;
                result.setResult(ok(updatesArray(found)));
                return true;
            }

            @Override
            public void release() {
                if (!result.isSetOrExpired()) result.setResult(ok(json.createArrayNode()));
            }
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
        String markup = replyMarkup(p);
        UUID replyTo = null;
        Long replySeq = replySeq(p);
        if (replySeq != null) {
            replyTo = store.messageIdBySeq(chat.id(), replySeq)
                    .orElseThrow(() -> BotApiException.badRequest("message to be replied not found"));
        }
        UUID topic = topicOf(chat, p);
        TgFormat.Result f = TgFormat.format(text, p.text("parse_mode"), p.node("entities"));
        String type = UpdateMapper.chatType(chat.type());
        throttle(bot, chat.id(), type == null || "private".equals(type));
        AppClient.Sent sent = app.sendMessage(bot.userId(), chat.id(), f.rich(), markup, replyTo, List.of(), topic);
        return messageJson(bot, chat, sent, f);
    }

    /** #750: message_thread_id -> UUID темы; нет такой темы (не форум, удалена, чужая) — 400 «message thread not found». */
    private UUID topicOf(BotStore.ChatRef chat, Params p) {
        Long num = p.longValue("message_thread_id");
        if (num == null) return null;
        return store.topicIdByNum(chat.id(), num).orElseThrow(() -> BotApiException.badRequest("message thread not found"));
    }

    private static Long replySeq(Params p) {
        Long id = p.longValue("reply_to_message_id");
        if (id != null) return id;
        JsonNode rp = p.node("reply_parameters");
        return rp != null && rp.path("message_id").canConvertToLong() ? rp.get("message_id").asLong() : null;
    }

    /** reply_markup: ровно один из inline_keyboard / keyboard / remove_keyboard / force_reply; до 8 КБ. */
    private String replyMarkup(Params p) {
        JsonNode m = p.node("reply_markup");
        if (m == null) return null;
        boolean ok = m.isObject() && (m.path("inline_keyboard").isArray() || m.path("keyboard").isArray()
                || m.path("remove_keyboard").asBoolean(false) || m.path("force_reply").asBoolean(false));
        if (ok && m.path("inline_keyboard").isArray()) {
            for (JsonNode row : m.get("inline_keyboard")) ok &= row.isArray();
        }
        if (!ok) throw BotApiException.badRequest("can't parse reply keyboard markup JSON object");
        String raw = m.toString();
        if (raw.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 8 * 1024) {
            throw BotApiException.badRequest("reply markup is too long");
        }
        return raw;
    }

    /** Message для ответа: text без разметки + entities; reply_markup — только inline_keyboard (как у Telegram). */
    private ObjectNode messageJson(BotStore.BotInfo bot, BotStore.ChatRef chat, AppClient.Sent sent, TgFormat.Result f) {
        return messageJson(bot, chat, sent, f, false);
    }

    private ObjectNode messageJson(BotStore.BotInfo bot, BotStore.ChatRef chat, AppClient.Sent sent, TgFormat.Result f,
                                   boolean asSticker) {
        boolean media = sent.attachments() != null && !sent.attachments().isEmpty();
        ObjectNode m = json.createObjectNode();
        m.put("message_id", sent.chatSeq());
        ObjectNode from = m.putObject("from");
        from.put("id", bot.tgNum());
        from.put("is_bot", true);
        from.put("first_name", bot.displayName());
        from.put("username", bot.username());
        ObjectNode c = m.putObject("chat");
        String type = UpdateMapper.chatType(chat.type());
        c.put("id", chat.tgNum());
        c.put("type", type == null ? "private" : type);
        m.put("date", sent.createdAt() == null ? java.time.Instant.now().getEpochSecond() : sent.createdAt().getEpochSecond());
        if (sent.editedAt() != null) m.put("edit_date", sent.editedAt().getEpochSecond());
        if (sent.topicThreadNum() != null) {
            m.put("message_thread_id", sent.topicThreadNum());
            m.put("is_topic_message", true);
        }
        if (media) BotMedia.put(m, sent.attachments(), asSticker);
        if (f != null) {
            m.put(media ? "caption" : "text", f.plain());
            if (!f.spans().isEmpty()) {
                ArrayNode ents = m.putArray(media ? "caption_entities" : "entities");
                for (TgFormat.Span sp : f.spans()) {
                    ObjectNode e = ents.addObject();
                    e.put("type", sp.type());
                    e.put("offset", sp.start());
                    e.put("length", sp.end() - sp.start());
                    if (sp.url() != null) e.put("url", sp.url());
                    if (sp.language() != null) e.put("language", sp.language());
                }
            }
        }
        if (sent.replyMarkup() != null) {
            try {
                JsonNode mk = json.readTree(sent.replyMarkup());
                if (mk.path("inline_keyboard").isArray()) m.set("reply_markup", mk);
            } catch (com.fasterxml.jackson.core.JsonProcessingException ignored) {
                // разметка сохранена как есть; в ответ не попадает
            }
        }
        return m;
    }

    // ---- медиа, getFile, forward/copy (#735) ----

    private static final Pattern FILE_ID = Pattern.compile("[0-9a-fA-F-]{36}");

    /** Источник файла: multipart-часть, attach://имя, http(s)-URL или file_id (UUID). Возвращает id вложения для отправки. */
    private UUID resolveFile(BotStore.BotInfo bot, Params p, HttpServletRequest req, String field, String kind, Integer duration) {
        Params.Upload part = Params.partFile(req, field);
        String value = p.text(field);
        if (part == null && (value == null || value.isBlank())) {
            throw BotApiException.badRequest("there is no " + field + " in the request");
        }
        if (part == null && value.startsWith("attach://")) {
            part = Params.partFile(req, value.substring("attach://".length()));
            if (part == null) throw BotApiException.badRequest("wrong file identifier/HTTP URL specified");
        }
        if (part != null) {
            if (part.bytes().length == 0) throw BotApiException.badRequest("file must be non-empty");
            return app.upload(bot.userId(), part.bytes(), part.fileName(), kind, part.contentType(), duration).fileId();
        }
        String v = value.trim();
        String lower = v.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return app.uploadByUrl(bot.userId(), v, kind, duration).fileId();
        }
        if (FILE_ID.matcher(v).matches()) {
            try {
                return app.file(bot.userId(), UUID.fromString(v)).fileId();
            } catch (IllegalArgumentException ignored) {
                // падаем ниже
            }
        }
        throw BotApiException.badRequest("wrong file_id");
    }

    private JsonNode sendMedia(BotStore.BotInfo bot, Params p, HttpServletRequest req, String field, String kind, boolean sticker) {
        BotStore.ChatRef chat = requireChat(p);
        Integer dur = null;
        if ("VOICE".equals(kind)) {
            Long d = p.longValue("duration");
            dur = (int) Math.max(1, d == null ? 1 : Math.min(d, 86_400));
        }
        String markup = replyMarkup(p);
        UUID replyTo = null;
        Long replySeq = replySeq(p);
        if (replySeq != null) {
            replyTo = store.messageIdBySeq(chat.id(), replySeq)
                    .orElseThrow(() -> BotApiException.badRequest("message to be replied not found"));
        }
        String caption = p.text("caption");
        UUID topic = topicOf(chat, p);
        TgFormat.Result f = caption == null || caption.isBlank() ? null
                : TgFormat.format(caption, p.text("parse_mode"), p.node("caption_entities"));
        String type = UpdateMapper.chatType(chat.type());
        throttle(bot, chat.id(), type == null || "private".equals(type));
        UUID fileId = resolveFile(bot, p, req, field, kind, dur);
        AppClient.Sent sent = app.sendMessage(bot.userId(), chat.id(), f == null ? null : f.rich(), markup, replyTo,
                List.of(fileId), topic);
        return messageJson(bot, chat, sent, f, sticker);
    }

    // ---- sendMediaGroup (#750): альбом = одно сообщение Spiritus с N вложениями ----

    static final int MIN_GROUP = 2;
    static final int MAX_GROUP = 10;
    private static final String BAD_SOURCE = "wrong file identifier/HTTP URL specified";

    /** Тип InputMedia -> вид вложения Spiritus. */
    private static String groupKind(String type) {
        return switch (type == null ? "" : type) {
            case "photo" -> "IMAGE";
            case "video" -> "VIDEO";
            case "document" -> "DOCUMENT";
            case "audio" -> "AUDIO";
            default -> null;
        };
    }

    /** Источник одного элемента альбома: attach://часть multipart, http(s)-URL или file_id. */
    private UUID resolveGroupFile(BotStore.BotInfo bot, HttpServletRequest req, String value, String kind) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) throw BotApiException.badRequest(BAD_SOURCE);
        if (v.startsWith("attach://")) {
            Params.Upload part = Params.partFile(req, v.substring("attach://".length()));
            if (part == null) throw BotApiException.badRequest(BAD_SOURCE);
            if (part.bytes().length == 0) throw BotApiException.badRequest("file must be non-empty");
            return app.upload(bot.userId(), part.bytes(), part.fileName(), kind, part.contentType(), null).fileId();
        }
        String lower = v.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return app.uploadByUrl(bot.userId(), v, kind, null).fileId();
        }
        if (FILE_ID.matcher(v).matches()) {
            try {
                return app.file(bot.userId(), UUID.fromString(v)).fileId();
            } catch (IllegalArgumentException ignored) {
                // падаем ниже
            }
        }
        throw BotApiException.badRequest(BAD_SOURCE);
    }

    private JsonNode sendMediaGroup(BotStore.BotInfo bot, Params p, HttpServletRequest req) {
        BotStore.ChatRef chat = requireChat(p);
        JsonNode media = p.node("media");
        if (media == null) throw BotApiException.badRequest("media is empty");
        if (!media.isArray()) throw BotApiException.badRequest("can't parse InputMedia: media must be an array");
        if (media.size() < MIN_GROUP || media.size() > MAX_GROUP) {
            throw BotApiException.badRequest("wrong number of media in the group: must be " + MIN_GROUP + "-" + MAX_GROUP);
        }
        List<String> kinds = new ArrayList<>();
        for (JsonNode item : media) {
            String type = item.isObject() && item.path("type").isTextual() ? item.get("type").asText() : null;
            String kind = groupKind(type);
            if (kind == null) throw BotApiException.badRequest("can't parse InputMedia: wrong type of the media");
            if (!item.path("media").isTextual() || item.get("media").asText().isBlank()) {
                throw BotApiException.badRequest(BAD_SOURCE);
            }
            kinds.add(kind);
        }
        boolean docs = kinds.contains("DOCUMENT");
        boolean audio = kinds.contains("AUDIO");
        if (docs && kinds.stream().anyMatch(k -> !k.equals("DOCUMENT"))) {
            throw BotApiException.badRequest("document can be grouped only with documents");
        }
        if (audio && kinds.stream().anyMatch(k -> !k.equals("AUDIO"))) {
            throw BotApiException.badRequest("audio can be grouped only with audio");
        }
        UUID replyTo = null;
        Long replySeq = replySeq(p);
        if (replySeq != null) {
            replyTo = store.messageIdBySeq(chat.id(), replySeq)
                    .orElseThrow(() -> BotApiException.badRequest("message to be replied not found"));
        }
        UUID topic = topicOf(chat, p);
        // подпись альбома — у первого элемента, где она задана (у Spiritus подпись одна на сообщение)
        int captionIdx = -1;
        TgFormat.Result f = null;
        for (int i = 0; i < media.size() && captionIdx < 0; i++) {
            JsonNode item = media.get(i);
            if (item.path("caption").isTextual() && !item.get("caption").asText().isBlank()) {
                captionIdx = i;
                String mode = item.path("parse_mode").isTextual() ? item.get("parse_mode").asText() : p.text("parse_mode");
                JsonNode ents = item.has("caption_entities") ? item.get("caption_entities") : null;
                f = TgFormat.format(item.get("caption").asText(), mode, ents);
            }
        }
        String type = UpdateMapper.chatType(chat.type());
        throttle(bot, chat.id(), type == null || "private".equals(type));
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < media.size(); i++) {
            ids.add(resolveGroupFile(bot, req, media.get(i).get("media").asText(), kinds.get(i)));
        }
        AppClient.Sent sent = app.sendMessage(bot.userId(), chat.id(), f == null ? null : f.rich(), null, replyTo, ids, topic);
        // app клонирует уже прикреплённые файлы под новым id, поэтому сопоставляем по позиции (порядок сохраняется)
        List<AppClient.File> files = sent.attachments() == null ? List.of() : sent.attachments();
        ArrayNode out = json.createArrayNode();
        for (int i = 0; i < ids.size(); i++) {
            AppClient.File file = i < files.size() ? files.get(i) : null;
            AppClient.Sent one = new AppClient.Sent(sent.messageId(), sent.chatId(), sent.chatSeq(), sent.createdAt(),
                    null, sent.editedAt(), file == null ? List.of() : List.of(file), sent.topicThreadNum());
            ObjectNode m = messageJson(bot, chat, one, i == captionIdx ? f : null);
            m.put("media_group_id", Long.toString(sent.chatSeq()));
            out.add(m);
        }
        return out;
    }

    private JsonNode getFile(BotStore.BotInfo bot, Params p) {
        String raw = p.text("file_id");
        if (raw == null || raw.isBlank()) throw BotApiException.badRequest("file_id is empty");
        UUID id;
        try {
            id = UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            throw BotApiException.badRequest("wrong file_id");
        }
        AppClient.File file = app.file(bot.userId(), id);
        ObjectNode n = json.createObjectNode();
        n.put("file_id", file.fileId().toString());
        n.put("file_unique_id", file.fileId().toString().replace("-", ""));
        n.put("file_size", file.sizeBytes());
        n.put("file_path", file.fileId() + "/" + file.fileName());
        return n;
    }

    private BotStore.ChatRef requireBotChat(BotStore.BotInfo bot, Params p, String field) {
        Long num = p.longValue(field);
        if (num == null) throw BotApiException.badRequest(field + " is empty");
        BotStore.ChatView v = store.chatForBot(num, bot.userId()).orElseThrow(() -> BotApiException.badRequest("chat not found"));
        return new BotStore.ChatRef(v.id(), v.tgNum(), v.type());
    }

    /** Общие проверки forward/copy: оба чата доступны боту (участник, не SECRET), сообщение найдено. */
    private record Transfer(BotStore.ChatRef target, BotStore.ChatRef source, UUID messageId, UUID topicId) {}

    private Transfer transfer(BotStore.BotInfo bot, Params p, String what) {
        BotStore.ChatRef target = requireBotChat(bot, p, "chat_id");
        BotStore.ChatRef source = requireBotChat(bot, p, "from_chat_id");
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        UUID id = store.messageIdBySeq(source.id(), seq)
                .orElseThrow(() -> BotApiException.badRequest("message to " + what + " not found"));
        UUID topic = topicOf(target, p);
        String type = UpdateMapper.chatType(target.type());
        throttle(bot, target.id(), type == null || "private".equals(type));
        return new Transfer(target, source, id, topic);
    }

    private JsonNode forwardMessage(BotStore.BotInfo bot, Params p) {
        Transfer t = transfer(bot, p, "forward");
        AppClient.Sent sent = app.forward(bot.userId(), t.target().id(), t.source().id(), t.messageId(), t.topicId());
        return messageJson(bot, t.target(), sent, null, false);
    }

    private JsonNode copyMessage(BotStore.BotInfo bot, Params p) {
        Transfer t = transfer(bot, p, "copy");
        String caption = p.text("caption");
        boolean replace = p.has("caption");
        TgFormat.Result f = !replace || caption == null || caption.isBlank() ? null
                : TgFormat.format(caption, p.text("parse_mode"), p.node("caption_entities"));
        String markup = replyMarkup(p);
        UUID replyTo = null;
        Long replySeq = replySeq(p);
        if (replySeq != null) {
            replyTo = store.messageIdBySeq(t.target().id(), replySeq)
                    .orElseThrow(() -> BotApiException.badRequest("message to be replied not found"));
        }
        AppClient.Sent sent = app.copy(bot.userId(), t.target().id(), t.source().id(), t.messageId(), replace,
                replace ? (f == null ? "" : f.rich()) : null, markup, replyTo, t.topicId());
        ObjectNode n = json.createObjectNode();
        n.put("message_id", sent.chatSeq());
        return n;
    }

    // ---- правка, удаление, «печатает» (#696) ----

    private JsonNode editMessage(BotStore.BotInfo bot, Params p, boolean markupOnly) {
        if (p.has("inline_message_id")) throw BotApiException.badRequest("inline_message_id is not supported");
        BotStore.ChatRef chat = requireChat(p);
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        UUID messageId = store.messageIdBySeq(chat.id(), seq)
                .orElseThrow(() -> BotApiException.badRequest("message to edit not found"));
        String markup = replyMarkup(p);
        TgFormat.Result f = null;
        if (!markupOnly) {
            String text = p.text("text");
            if (text == null || text.isBlank()) throw BotApiException.badRequest("message text is empty");
            f = TgFormat.format(text, p.text("parse_mode"), p.node("entities"));
        }
        throttle(bot, null, false);
        AppClient.Sent sent = app.editMessage(bot.userId(), chat.id(), messageId, f == null ? null : f.rich(), markup, markupOnly);
        return messageJson(bot, chat, sent, f);
    }

    private JsonNode deleteMessage(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        UUID messageId = store.messageIdBySeq(chat.id(), seq)
                .orElseThrow(() -> BotApiException.badRequest("message to delete not found"));
        throttle(bot, null, false);
        app.deleteMessage(bot.userId(), chat.id(), messageId);
        return json.getNodeFactory().booleanNode(true);
    }

    // ---- опросы и реакции (#749) ----

    private JsonNode sendPoll(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        String question = p.text("question");
        if (question == null || question.isBlank()) throw BotApiException.badRequest("poll question is empty");
        String type = p.text("type");
        if (type != null && !type.isBlank() && !"regular".equals(type)) {
            throw BotApiException.badRequest("poll type " + type + " is not supported");
        }
        JsonNode raw = p.node("options");
        if (raw == null || !raw.isArray()) throw BotApiException.badRequest("poll options must be an array");
        List<String> options = new ArrayList<>();
        for (JsonNode o : raw) {
            String t = o.isTextual() ? o.asText() : o.isObject() && o.path("text").isTextual() ? o.get("text").asText() : null;
            if (t == null || t.isBlank()) throw BotApiException.badRequest("poll option text is empty");
            options.add(t);
        }
        if (options.size() < 2) throw BotApiException.badRequest("poll must have at least 2 options");
        if (options.size() > 12) throw BotApiException.badRequest("poll can't have more than 12 options");
        boolean anonymous = !p.has("is_anonymous") || p.bool("is_anonymous");
        UUID replyTo = null;
        Long replySeq = replySeq(p);
        if (replySeq != null) {
            replyTo = store.messageIdBySeq(chat.id(), replySeq)
                    .orElseThrow(() -> BotApiException.badRequest("message to be replied not found"));
        }
        UUID topic = topicOf(chat, p);
        String chatType = UpdateMapper.chatType(chat.type());
        throttle(bot, chat.id(), chatType == null || "private".equals(chatType));
        AppClient.PollSent sent = app.sendPoll(bot.userId(), chat.id(), question, options,
                p.bool("allows_multiple_answers"), anonymous, replyTo, topic);
        AppClient.Sent base = new AppClient.Sent(sent.messageId(), sent.chatId(), sent.chatSeq(), sent.createdAt(), null, null,
                List.of(), sent.topicThreadNum());
        ObjectNode m = messageJson(bot, chat, base, null);
        m.set("poll", pollJson(sent.poll()));
        return m;
    }

    private JsonNode stopPoll(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        UUID messageId = store.messageIdBySeq(chat.id(), seq)
                .orElseThrow(() -> BotApiException.badRequest("message with poll to stop not found"));
        throttle(bot, null, false);
        try {
            return pollJson(app.stopPoll(bot.userId(), chat.id(), messageId));
        } catch (BotApiException e) {
            if (e.code() == 400) throw BotApiException.badRequest("message can't be stopped");
            throw e;
        }
    }

    private ObjectNode pollJson(AppClient.Poll poll) {
        ObjectNode n = json.createObjectNode();
        n.put("id", poll.id().toString());
        n.put("question", poll.question());
        ArrayNode opts = n.putArray("options");
        for (AppClient.PollOption o : poll.options()) {
            ObjectNode on = opts.addObject();
            on.put("text", o.text());
            on.put("voter_count", o.votes());
        }
        n.put("total_voter_count", poll.voters());
        n.put("is_closed", poll.closed());
        n.put("is_anonymous", poll.anonymous());
        n.put("type", "regular");
        n.put("allows_multiple_answers", poll.multiple());
        return n;
    }

    private JsonNode setMessageReaction(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        JsonNode raw = p.node("reaction");
        String emoji = null;
        if (raw != null && !raw.isArray()) throw BotApiException.badRequest("reaction must be an array");
        if (raw != null && raw.size() > 1) throw BotApiException.badRequest("REACTION_INVALID");
        if (raw != null && raw.size() == 1) {
            JsonNode r = raw.get(0);
            if (!r.isObject() || !"emoji".equals(r.path("type").asText()) || !r.path("emoji").isTextual()
                    || r.get("emoji").asText().isBlank()) {
                throw BotApiException.badRequest("REACTION_INVALID");
            }
            emoji = r.get("emoji").asText();
        }
        UUID messageId = store.messageIdBySeq(chat.id(), seq)
                .orElseThrow(() -> BotApiException.badRequest("message to react not found"));
        throttle(bot, null, false);
        if (emoji == null) app.removeReaction(bot.userId(), chat.id(), messageId);
        else app.setReaction(bot.userId(), chat.id(), messageId, emoji);
        return json.getNodeFactory().booleanNode(true);
    }

    /** Любой action — «печатает…» (отдельных «отправляет фото» и т.п. в Spiritus нет). */
    private JsonNode chatAction(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        String action = p.text("action");
        if (action == null || action.isBlank()) throw BotApiException.badRequest("action is empty");
        throttle(bot, null, false);
        app.typing(bot.userId(), chat.id());
        return json.getNodeFactory().booleanNode(true);
    }

    private BotStore.ChatRef requireChat(Params p) {
        Long chatNum = p.longValue("chat_id");
        if (chatNum == null) throw BotApiException.badRequest("chat_id is empty");
        return store.chatByTgId(chatNum).orElseThrow(() -> BotApiException.badRequest("chat not found"));
    }

    // ---- команды (#696) ----

    /** Область для app: DEFAULT или CHAT (+ id чата). */
    private record Scope(String scope, UUID chatId) {}

    /** default/all_* -> DEFAULT; chat, chat_administrators, chat_member -> CHAT (chat_id из scope). */
    private Scope scope(Params p) {
        JsonNode sc = p.node("scope");
        String type = sc == null ? "default" : sc.path("type").asText("default");
        if (type.equals("default") || type.startsWith("all_")) return new Scope("DEFAULT", null);
        if (type.equals("chat") || type.equals("chat_administrators") || type.equals("chat_member")) {
            JsonNode id = sc.path("chat_id");
            if (!id.canConvertToLong()) throw BotApiException.badRequest("chat_id is empty");
            BotStore.ChatRef chat = store.chatByTgId(id.asLong()).orElseThrow(() -> BotApiException.badRequest("chat not found"));
            return new Scope("CHAT", chat.id());
        }
        throw BotApiException.badRequest("wrong scope type");
    }

    private static String language(Params p) {
        String l = p.text("language_code");
        return l == null || l.isBlank() ? null : l.trim();
    }

    private JsonNode setCommands(BotStore.BotInfo bot, Params p) {
        JsonNode raw = p.node("commands");
        if (raw == null || !raw.isArray()) throw BotApiException.badRequest("commands must be an array");
        if (raw.size() > 100) throw BotApiException.badRequest("too many commands specified");
        List<AppClient.Command> list = new ArrayList<>();
        for (JsonNode c : raw) {
            if (!c.path("command").isTextual() || !c.path("description").isTextual()) {
                throw BotApiException.badRequest("command and description are required");
            }
            list.add(new AppClient.Command(c.get("command").asText(), c.get("description").asText()));
        }
        Scope sc = scope(p);
        throttle(bot, null, false);
        app.setCommands(bot.userId(), sc.scope(), sc.chatId(), language(p), list);
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode getCommands(BotStore.BotInfo bot, Params p) {
        Scope sc = scope(p);
        ArrayNode out = json.createArrayNode();
        for (AppClient.Command c : app.getCommands(bot.userId(), sc.scope(), sc.chatId(), language(p))) {
            out.addObject().put("command", c.command()).put("description", c.description());
        }
        return out;
    }

    private JsonNode deleteCommands(BotStore.BotInfo bot, Params p) {
        Scope sc = scope(p);
        throttle(bot, null, false);
        app.deleteCommands(bot.userId(), sc.scope(), sc.chatId(), language(p));
        return json.getNodeFactory().booleanNode(true);
    }

    // ---- getChat (#696) ----

    private JsonNode getChat(BotStore.BotInfo bot, Params p) {
        Long chatNum = p.longValue("chat_id");
        if (chatNum == null) throw BotApiException.badRequest("chat_id is empty");
        BotStore.ChatView chat = store.chatForBot(chatNum, bot.userId())
                .orElseThrow(() -> BotApiException.badRequest("chat not found"));
        ObjectNode n = json.createObjectNode();
        String type = UpdateMapper.chatType(chat.type());
        n.put("id", chat.tgNum());
        n.put("type", type == null ? "private" : type);
        if ("private".equals(n.get("type").asText())) {
            if (chat.peer() != null) {
                n.put("first_name", chat.peer().displayName());
                if (chat.peer().username() != null) n.put("username", chat.peer().username());
            }
        } else if (chat.title() != null) {
            n.put("title", chat.title());
        }
        if (chat.forum()) n.put("is_forum", true);
        return n;
    }

    // ---- участники чата (#698) ----

    private BotStore.ChatView memberChat(BotStore.BotInfo bot, Params p) {
        Long chatNum = p.longValue("chat_id");
        if (chatNum == null) throw BotApiException.badRequest("chat_id is empty");
        return store.chatForBot(chatNum, bot.userId()).orElseThrow(() -> BotApiException.badRequest("chat not found"));
    }

    private ObjectNode chatMemberJson(AppClient.Member m, boolean channel) {
        BotStore.UserInfo u = store.user(m.userId()).orElseThrow(() -> BotApiException.badRequest("user not found"));
        AppClient.Restrictions r = m.restrictions();
        return mapper.chatMember(u, m.status(), channel, r == null ? null
                : new UpdateMapper.Perms(r.canSendMessages(), r.canSendMedia(), r.canSendPolls(), r.canSendOther(),
                        r.untilDate() == null ? 0 : r.untilDate().getEpochSecond()));
    }

    private JsonNode getChatMember(BotStore.BotInfo bot, Params p) {
        BotStore.ChatView chat = memberChat(bot, p);
        Long userNum = p.longValue("user_id");
        if (userNum == null) throw BotApiException.badRequest("user_id is empty");
        UUID userId = store.userIdByTgNum(userNum).orElseThrow(() -> BotApiException.badRequest("user not found"));
        return chatMemberJson(app.member(bot.userId(), chat.id(), userId), "channel".equals(UpdateMapper.chatType(chat.type())));
    }

    private JsonNode getChatAdministrators(BotStore.BotInfo bot, Params p) {
        BotStore.ChatView chat = memberChat(bot, p);
        boolean channel = "channel".equals(UpdateMapper.chatType(chat.type()));
        ArrayNode out = json.createArrayNode();
        for (AppClient.Member m : app.admins(bot.userId(), chat.id())) out.add(chatMemberJson(m, channel));
        return out;
    }

    private JsonNode getChatMemberCount(BotStore.BotInfo bot, Params p) {
        BotStore.ChatView chat = memberChat(bot, p);
        return json.getNodeFactory().numberNode(app.memberCount(bot.userId(), chat.id()));
    }

    // ---- модерация и закрепление (#748) ----

    private UUID requireUser(Params p) {
        Long userNum = p.longValue("user_id");
        if (userNum == null) throw BotApiException.badRequest("user_id is empty");
        return store.userIdByTgNum(userNum).orElseThrow(() -> BotApiException.badRequest("user not found"));
    }

    /** until_date — Unix-время; 0 или нет — навсегда. revoke_messages не поддерживается и игнорируется. */
    private JsonNode banChatMember(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        UUID userId = requireUser(p);
        Long until = p.longValue("until_date");
        throttle(bot, null, false);
        app.ban(bot.userId(), chat.id(), userId, until == null || until <= 0 ? null : java.time.Instant.ofEpochSecond(until));
        return json.getNodeFactory().booleanNode(true);
    }

    /**
     * #752: restrictChatMember. Медиа-права Telegram (photos/videos/audios/documents/voice_notes/video_notes) сворачиваются
     * в одно can_send_media (любое false — запрещено), other_messages — стикеры/GIF/inline. Отсутствующее право = false,
     * как в Telegram. Без use_independent_chat_permissions media/polls/other подразумевают can_send_messages.
     */
    private JsonNode restrictChatMember(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        UUID userId = requireUser(p);
        JsonNode perms = p.node("permissions");
        if (perms == null || !perms.isObject()) throw BotApiException.badRequest("permissions is empty");
        boolean media = true;
        for (String f : new String[]{"can_send_photos", "can_send_videos", "can_send_audios", "can_send_documents",
                "can_send_voice_notes", "can_send_video_notes"}) {
            media &= perms.path(f).asBoolean(false);
        }
        boolean polls = perms.path("can_send_polls").asBoolean(false);
        boolean other = perms.path("can_send_other_messages").asBoolean(false);
        boolean messages = perms.path("can_send_messages").asBoolean(false);
        if (!p.bool("use_independent_chat_permissions")) messages = messages || media || polls || other;
        Long until = p.longValue("until_date");
        throttle(bot, null, false);
        app.restrict(bot.userId(), chat.id(), userId, new AppClient.Restrictions(messages, media, polls, other,
                until == null || until <= 0 ? null : java.time.Instant.ofEpochSecond(until)));
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode unbanChatMember(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        UUID userId = requireUser(p);
        throttle(bot, null, false);
        app.unban(bot.userId(), chat.id(), userId, p.bool("only_if_banned"));
        return json.getNodeFactory().booleanNode(true);
    }

    private JsonNode pinChatMessage(BotStore.BotInfo bot, Params p) {
        BotStore.ChatRef chat = requireChat(p);
        Long seq = p.longValue("message_id");
        if (seq == null) throw BotApiException.badRequest("message_id is empty");
        throttle(bot, null, false);
        app.pin(bot.userId(), chat.id(), seq);
        return json.getNodeFactory().booleanNode(true);
    }

    /** Закреплено одно сообщение: unpin без message_id и unpinAll снимают его, с message_id — только совпавшее. */
    private JsonNode unpinChatMessage(BotStore.BotInfo bot, Params p, boolean all) {
        BotStore.ChatRef chat = requireChat(p);
        Long seq = all ? null : p.longValue("message_id");
        throttle(bot, null, false);
        app.unpin(bot.userId(), chat.id(), seq);
        return json.getNodeFactory().booleanNode(true);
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
        answers.inline(new AnswerPublisher.InlineAnswer(id, AnswerPublisher.convertResults(resolveInlineMedia(bot, results)),
                cache == null ? null : (int) Math.max(0, Math.min(cache, Integer.MAX_VALUE)),
                p.bool("is_personal"), p.text("next_offset"), AnswerPublisher.switchPm(json, p)));
        return json.getNodeFactory().booleanNode(true);
    }

    private static final int MAX_INLINE_RESULTS = 50;
    /** Сколько URL скачивается за один answerInlineQuery (остальные — только file_id). */
    private static final int MAX_INLINE_URL_FETCHES = 10;
    /** После этого срока (мс от начала ответа) новые URL не скачиваются; уже идущая загрузка ограничена таймаутом app. */
    private static final long INLINE_URL_DEADLINE_MS = 8_000;

    /**
     * #740: медиа-результаты Bot API (photo/gif/mpeg4_gif/document; *_url и *_file_id) -> {type, attachment_id,
     * thumb_attachment_id}. URL скачивает spiritus-app через SafeHttpFetcher (SSRF-защита) и кладёт вложением бота;
     * клиентам превью отдаётся с нашего сервера, внешний адрес они не трогают. Результат, чей файл не получен,
     * отбрасывается, миниатюра — нет (результат остаётся без неё). sticker_file_id -> sticker_id.
     */
    private ArrayNode resolveInlineMedia(BotStore.BotInfo bot, JsonNode results) {
        ArrayNode out = json.createArrayNode();
        // один ответ не держит запрос дольше разумного (клиент ждёт секунды): {осталось скачиваний, срок (мс)}
        long[] urlBudget = {MAX_INLINE_URL_FETCHES, System.currentTimeMillis() + INLINE_URL_DEADLINE_MS};
        for (JsonNode r : results) {
            if (out.size() >= MAX_INLINE_RESULTS) break;
            if (!(r instanceof ObjectNode src)) continue;
            String type = src.path("type").asText("");
            String prefix = switch (type) {
                case "photo" -> "photo";
                case "gif" -> "gif";
                case "mpeg4_gif" -> "mpeg4";
                case "document" -> "document";
                default -> null;
            };
            if (type.equals("sticker") && src.path("sticker_file_id").isTextual() && !src.has("sticker_id")) {
                ObjectNode o = src.deepCopy();
                o.put("sticker_id", o.remove("sticker_file_id").asText());
                out.add(o);
                continue;
            }
            if (prefix == null || src.has("attachment_id")) {
                out.add(r);
                continue;
            }
            String source = firstText(src, prefix + "_file_id", prefix + "_url");
            if (source == null) continue;
            UUID attachment = inlineFile(bot, source, urlBudget);
            if (attachment == null) continue;
            ObjectNode o = src.deepCopy();
            o.put("type", type.equals("mpeg4_gif") ? "gif" : type);
            o.put("attachment_id", attachment.toString());
            String thumb = firstText(src, "thumbnail_url", "thumb_url");
            if (thumb != null) {
                UUID t = inlineFile(bot, thumb, urlBudget);
                if (t != null) o.put("thumb_attachment_id", t.toString());
            }
            if (prefix.equals("gif") || prefix.equals("mpeg4")) {
                if (src.path(prefix + "_width").isInt()) o.set("width", src.get(prefix + "_width"));
                if (src.path(prefix + "_height").isInt()) o.set("height", src.get(prefix + "_height"));
            } else if (prefix.equals("photo")) {
                if (src.path("photo_width").isInt()) o.set("width", src.get("photo_width"));
                if (src.path("photo_height").isInt()) o.set("height", src.get("photo_height"));
            }
            out.add(o);
        }
        return out;
    }

    private static String firstText(ObjectNode n, String... fields) {
        for (String f : fields) {
            if (n.path(f).isTextual() && !n.get(f).asText().isBlank()) return n.get(f).asText().trim();
        }
        return null;
    }

    /** file_id (UUID) или http(s)-URL -> id вложения бота; не получилось — null. */
    private UUID inlineFile(BotStore.BotInfo bot, String v, long[] urlBudget) {
        try {
            String lower = v.toLowerCase(Locale.ROOT);
            if (lower.startsWith("http://") || lower.startsWith("https://")) {
                // лимит скачиваний или срок за ответ исчерпан — результат без этого файла
                if (urlBudget[0]-- <= 0 || System.currentTimeMillis() > urlBudget[1]) return null;
                return app.uploadByUrl(bot.userId(), v, null, null).fileId();
            }
            if (FILE_ID.matcher(v).matches()) return app.file(bot.userId(), UUID.fromString(v)).fileId();
        } catch (BotApiException | IllegalArgumentException e) {
            // файл недоступен — результат/миниатюра отбрасываются
        }
        return null;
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
