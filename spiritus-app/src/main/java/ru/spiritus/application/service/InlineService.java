package ru.spiritus.application.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.InlineStore;
import ru.spiritus.application.port.out.RateLimiter;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * #700: inline-режим «@bot запрос». Запрос уходит боту событием {@code bot.update.inline_query} (очередь
 * {@code bot-updates}), ответ приходит в {@code bot-inline-answers} ({@link #complete}); ожидание — до таймаута
 * ({@code spiritus.bots.inline-timeout-ms}, 10 с), затем пустой ответ. Реестр ожиданий — в памяти (по природе
 * локален), кеш ответов и реестр queryId (TTL 10 мин) — в {@link InlineStore} (Redis, #715). Частота запросов
 * ограничена на пару пользователь+бот ({@link RateLimiter}), превышение — 429 {@code err_rate_limited}.
 */
@Service
public class InlineService {
    private static final Logger log = LoggerFactory.getLogger(InlineService.class);
    public static final int MAX_QUERY_LENGTH = 256;
    public static final int MAX_OFFSET_LENGTH = 64;
    public static final int DEFAULT_CACHE_TIME = 300;
    public static final int MAX_CACHE_TIME = 3600;
    private static final ObjectMapper JSON = new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private static final Pattern START_PARAMETER = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** Сырой ответ бота (внутренний формат результатов, см. {@link InlineResultNormalizer}). */
    public record RawAnswer(List<JsonNode> results, Integer cacheTime, boolean isPersonal, String nextOffset, JsonNode switchPm) {}

    public record SwitchPm(String text, String startParameter) {}

    /** Ответ клиенту: queryId/cacheTime — null у пустого ответа (inline выключен, таймаут). */
    public record Answer(UUID queryId, List<InlineResultNormalizer.Result> results, String nextOffset,
                         Integer cacheTime, SwitchPm switchPm) {
        static final Answer EMPTY = new Answer(null, List.of(), null, null, null);
    }

    public record BotInfo(UUID botId, String username, String displayName, String placeholder) {}

    record Normalized(List<InlineResultNormalizer.Result> results, String nextOffset, int cacheTime, SwitchPm switchPm) {}

    record Registered(UUID botId, UUID userId, String query, Map<String, InlineResultNormalizer.Result> results) {}

    private final UserRepository users;
    private final BotRepository bots;
    private final ChatRepository chats;
    private final AttachmentRepository attachments;
    private final FileStorage fileStorage;
    private final StickerPackService stickers;
    private final MessageService messages;
    private final BotUpdatePublisher publisher;
    private final RateLimiter limiter;
    private final InlineStore store;
    private final long timeoutMs;
    private final int ratePerSecond;
    private final int ratePerMinute;
    /** Не final: тесты сокращают срок жизни queryId. */
    private long queryTtlMs;

    private final Map<UUID, CompletableFuture<RawAnswer>> pending = new ConcurrentHashMap<>();

    public InlineService(UserRepository users, BotRepository bots, ChatRepository chats, AttachmentRepository attachments,
                         FileStorage fileStorage, StickerPackService stickers, MessageService messages,
                         BotUpdatePublisher publisher, RateLimiter limiter, InlineStore store,
                         @Value("${spiritus.bots.inline-timeout-ms:10000}") long timeoutMs,
                         @Value("${spiritus.bots.inline-query-ttl-ms:600000}") long queryTtlMs,
                         @Value("${spiritus.bots.inline-rate-per-second:10}") int ratePerSecond,
                         @Value("${spiritus.bots.inline-rate-per-minute:120}") int ratePerMinute) {
        this.users = users;
        this.bots = bots;
        this.chats = chats;
        this.attachments = attachments;
        this.fileStorage = fileStorage;
        this.stickers = stickers;
        this.messages = messages;
        this.publisher = publisher;
        this.limiter = limiter;
        this.store = store;
        this.timeoutMs = timeoutMs;
        this.queryTtlMs = queryTtlMs;
        this.ratePerSecond = ratePerSecond;
        this.ratePerMinute = ratePerMinute;
    }

    // ---------- запрос результатов ----------

    public CompletableFuture<Answer> query(UUID userId, String botUsername, String q, String offset, UUID chatId) {
        String query = q == null ? "" : q;
        String off = offset == null ? "" : offset;
        if (query.length() > MAX_QUERY_LENGTH) throw ApiException.validation("q must be at most " + MAX_QUERY_LENGTH + " characters");
        if (off.length() > MAX_OFFSET_LENGTH) throw ApiException.validation("offset must be at most " + MAX_OFFSET_LENGTH + " characters");
        User botUser = requireBotUser(botUsername);
        Bot bot = bots.findByUserId(botUser.getId()).orElseThrow(() -> ApiException.notFound("bot"));
        String chatType = null;
        UUID eventChatId = null;
        if (chatId != null) {
            chats.findParticipant(chatId, userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
            Chat chat = chats.findChatById(chatId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
            if (chat.isSecret()) throw ApiException.forbidden("inline mode is not available in secret chats");
            chatType = chat.getType().name();
            // как в Telegram: chatId получает только бот-участник чата, остальным — лишь chatType
            if (chats.findParticipant(chatId, botUser.getId()).isPresent()) eventChatId = chatId;
        }
        if (!bot.isInlineEnabled()) return CompletableFuture.completedFuture(Answer.EMPTY);

        String rlKey = "inline:" + userId + ":" + bot.getUserId();
        if (!limiter.tryAcquire(rlKey + ":s", ratePerSecond, Duration.ofSeconds(1))
                || !limiter.tryAcquire(rlKey + ":m", ratePerMinute, Duration.ofMinutes(1))) {
            throw ApiException.tooManyRequests();
        }

        Normalized cached = cached(bot.getUserId(), query, off, userId);
        if (cached != null) return CompletableFuture.completedFuture(register(bot.getUserId(), userId, query, cached));

        UUID queryId = UUID.randomUUID();
        CompletableFuture<RawAnswer> future = new CompletableFuture<>();
        pending.put(queryId, future);
        CompletableFuture<Answer> result = future.orTimeout(timeoutMs, TimeUnit.MILLISECONDS).handle((raw, e) -> {
            pending.remove(queryId);
            if (raw == null) return Answer.EMPTY;
            try {
                Normalized n = normalize(bot.getUserId(), raw);
                store(bot.getUserId(), query, off, userId, raw.isPersonal(), n);
                return register(queryId, bot.getUserId(), userId, query, n);
            } catch (RuntimeException ex) {
                log.warn("failed to process inline answer of bot {}: {}", bot.getUserId(), ex.getMessage());
                return Answer.EMPTY;
            }
        });
        try {
            publisher.publishInlineQuery(new BotUpdatePublisher.InlineQuery(queryId, bot.getUserId(), userId, query, off,
                    eventChatId, chatType, Instant.now()));
        } catch (RuntimeException e) {
            log.warn("failed to publish inline_query for bot {}: {}", bot.getUserId(), e.getMessage());
            future.complete(null);
        }
        return result;
    }

    /** Ответ бота из очереди {@code bot-inline-answers}; неизвестный/просроченный queryId игнорируется. */
    public void complete(UUID queryId, RawAnswer answer) {
        CompletableFuture<RawAnswer> f = queryId == null ? null : pending.remove(queryId);
        if (f != null) f.complete(answer);
    }

    private User requireBotUser(String username) {
        String name = username == null ? "" : username.trim();
        if (name.startsWith("@")) name = name.substring(1);
        if (name.isEmpty()) throw ApiException.validation("botUsername is required");
        User u = users.findByUsernameIgnoreCase(name).orElseThrow(() -> ApiException.notFound("bot"));
        if (!u.isBot()) throw ApiException.notFound("bot");
        return u;
    }

    // ---------- нормализация и кеш ----------

    private Normalized normalize(UUID botId, RawAnswer raw) {
        List<InlineResultNormalizer.Result> ok = new ArrayList<>();
        for (InlineResultNormalizer.Result r : InlineResultNormalizer.normalize(raw.results())) {
            InlineResultNormalizer.Result checked = checkFiles(botId, r);
            if (checked != null) ok.add(checked);
        }
        int cacheTime = raw.cacheTime() == null ? DEFAULT_CACHE_TIME : Math.max(0, Math.min(MAX_CACHE_TIME, raw.cacheTime()));
        String next = raw.nextOffset() == null || raw.nextOffset().isBlank() || raw.nextOffset().length() > MAX_OFFSET_LENGTH
                ? null : raw.nextOffset();
        return new Normalized(ok, next, cacheTime, switchPm(raw.switchPm()));
    }

    private static SwitchPm switchPm(JsonNode n) {
        if (n == null || !n.isObject()) return null;
        String text = n.path("text").isTextual() ? n.get("text").asText().trim() : "";
        String param = n.path("startParameter").isTextual() ? n.get("startParameter").asText() : "";
        if (text.isEmpty() || text.length() > 64 || !START_PARAMETER.matcher(param).matches()) return null;
        return new SwitchPm(text, param);
    }

    /** Файлы результата — только вложения самого бота; иначе результат (или миниатюра) отбрасывается. */
    private InlineResultNormalizer.Result checkFiles(UUID botId, InlineResultNormalizer.Result r) {
        InlineResultNormalizer.Result res = r;
        if (res.thumbAttachmentId() != null) {
            Attachment thumb = attachments.findById(res.thumbAttachmentId()).orElse(null);
            boolean valid = thumb != null && thumb.getUploaderId().equals(botId) && thumb.getKind() == AttachmentKind.IMAGE;
            if (!valid) res = res.withThumb(null);
        }
        if (res.stickerId() != null) { // несуществующие/удалённые/недоступные боту стикеры отсеиваются
            try {
                stickers.resolveStickerForInline(botId, res.stickerId());
            } catch (ApiException e) {
                return null;
            }
            return res;
        }
        if (res.attachmentId() == null) return res;
        Attachment a = attachments.findById(res.attachmentId()).orElse(null);
        if (a == null || !a.getUploaderId().equals(botId)) return null;
        AttachmentKind k = a.getKind();
        boolean kindOk = switch (res.type()) {
            case "photo" -> k == AttachmentKind.IMAGE;
            case "gif" -> k == AttachmentKind.IMAGE || k == AttachmentKind.VIDEO;
            default -> k != AttachmentKind.STICKER;
        };
        if (!kindOk) return null;
        return res.type().equals("document") ? res.withFile(a.getFileName(), a.getContentType(), a.getSizeBytes()) : res;
    }

    private Normalized cached(UUID botId, String query, String offset, UUID userId) {
        for (UUID owner : new UUID[]{null, userId}) { // общий кеш, затем персональный (isPersonal)
            Optional<String> json = store.getCache(botId, query, offset, owner);
            if (json.isEmpty()) continue;
            try {
                Normalized n = JSON.readValue(json.get(), Normalized.class);
                return new Normalized(n.results().stream().map(InlineResultNormalizer.Result::withoutNullNodes).toList(),
                        n.nextOffset(), n.cacheTime(), n.switchPm());
            } catch (Exception e) {
                log.warn("bad inline cache entry of bot {}: {}", botId, e.getMessage());
            }
        }
        return null;
    }

    private void store(UUID botId, String query, String offset, UUID userId, boolean personal, Normalized n) {
        if (n.cacheTime() <= 0) return;
        try {
            store.putCache(botId, query, offset, personal ? userId : null, JSON.writeValueAsString(n),
                    Duration.ofSeconds(n.cacheTime()));
        } catch (Exception e) {
            log.warn("failed to cache inline answer of bot {}: {}", botId, e.getMessage());
        }
    }

    private Answer register(UUID botId, UUID userId, String query, Normalized n) {
        return register(UUID.randomUUID(), botId, userId, query, n);
    }

    private Answer register(UUID queryId, UUID botId, UUID userId, String query, Normalized n) {
        Map<String, InlineResultNormalizer.Result> byId = new LinkedHashMap<>();
        for (InlineResultNormalizer.Result r : n.results()) byId.put(r.id(), r);
        try {
            store.register(queryId, JSON.writeValueAsString(new Registered(botId, userId, query, byId)),
                    Duration.ofMillis(queryTtlMs));
        } catch (Exception e) {
            throw new IllegalStateException("failed to register inline query: " + e.getMessage(), e);
        }
        return new Answer(queryId, n.results(), n.nextOffset(), n.cacheTime(), n.switchPm());
    }

    private Registered requireRegistered(UUID userId, UUID queryId) {
        Registered reg = null;
        if (queryId != null) {
            Optional<String> json = store.find(queryId);
            if (json.isPresent()) {
                try {
                    Registered r = JSON.readValue(json.get(), Registered.class);
                    Map<String, InlineResultNormalizer.Result> clean = new LinkedHashMap<>();
                    r.results().forEach((k, v) -> clean.put(k, v.withoutNullNodes()));
                    reg = new Registered(r.botId(), r.userId(), r.query(), clean);
                } catch (Exception e) {
                    log.warn("bad inline query entry {}: {}", queryId, e.getMessage());
                }
            }
        }
        if (reg == null || !reg.userId().equals(userId)) throw ApiException.notFound("inline query");
        return reg;
    }

    // ---------- отправка и превью ----------

    /** Отправить выбранный результат от имени пользователя с пометкой «via @bot»; затем chosen_inline_result боту. */
    public Message send(UUID userId, UUID queryId, String resultId, UUID chatId, UUID topicId, UUID replyToMessageId) {
        Registered reg = requireRegistered(userId, queryId);
        InlineResultNormalizer.Result r = resultId == null ? null : reg.results().get(resultId);
        if (r == null) throw ApiException.notFound("inline result");

        String body;
        String markup;
        List<Attachment> files = new ArrayList<>();
        UUID stickerId = null;
        switch (r.type()) {
            case "article" -> {
                body = r.text();
                markup = json(r.messageReplyMarkup() != null ? r.messageReplyMarkup() : r.replyMarkup());
            }
            case "sticker" -> {
                body = null;
                stickerId = r.stickerId();
                markup = json(r.replyMarkup());
            }
            default -> {
                body = r.caption();
                markup = json(r.replyMarkup());
                files.add(attachments.findById(r.attachmentId()).orElseThrow(() -> ApiException.notFound("inline result")));
            }
        }
        Message message = messages.sendInlineResult(userId, chatId, reg.botId(), body, markup, files, stickerId,
                topicId, replyToMessageId);
        try {
            publisher.publishChosenInlineResult(new BotUpdatePublisher.ChosenInlineResult(queryId, r.id(), reg.botId(),
                    userId, reg.query(), chatId, message.getId(),
                    message.getChatSeq() == null ? 0L : message.getChatSeq(), Instant.now()));
        } catch (RuntimeException e) {
            log.warn("failed to publish chosen_inline_result for bot {}: {}", reg.botId(), e.getMessage());
        }
        return message;
    }

    /** Превью результата (миниатюра/файл/стикер) — только по живому queryId текущего пользователя. */
    public AttachmentService.AttachmentContent preview(UUID userId, UUID queryId, String resultId) {
        Registered reg = requireRegistered(userId, queryId);
        InlineResultNormalizer.Result r = resultId == null ? null : reg.results().get(resultId);
        if (r == null || !r.hasPreview()) throw ApiException.notFound("inline preview");
        if (r.stickerId() != null) {
            StickerPackService.StickerSnapshot s = stickers.resolveStickerForInline(reg.botId(), r.stickerId());
            return new AttachmentService.AttachmentContent(fileStorage.get(s.storageKey()), "sticker",
                    s.contentType(), s.sizeBytes());
        }
        UUID id = r.thumbAttachmentId() != null ? r.thumbAttachmentId() : r.attachmentId();
        Attachment a = attachments.findById(id).orElseThrow(() -> ApiException.notFound("inline preview"));
        if (a.hasThumb()) {
            return new AttachmentService.AttachmentContent(fileStorage.get(a.getThumbStorageKey()), a.getFileName(),
                    a.getThumbContentType(), a.getThumbSizeBytes());
        }
        if (a.hasProcessedVariant()) {
            return new AttachmentService.AttachmentContent(fileStorage.get(a.getProcessedStorageKey()), a.getFileName(),
                    a.getProcessedContentType(), a.getProcessedSizeBytes());
        }
        return new AttachmentService.AttachmentContent(fileStorage.get(a.getStorageKey()), a.getFileName(),
                a.getContentType(), a.getSizeBytes());
    }

    /** Данные inline-бота для UI (подсказка в поле ввода); бот без inline — 404. */
    public BotInfo botInfo(String username) {
        User u = requireBotUser(username);
        Bot bot = bots.findByUserId(u.getId()).orElseThrow(() -> ApiException.notFound("bot"));
        if (!bot.isInlineEnabled()) throw ApiException.notFound("bot");
        return new BotInfo(u.getId(), u.getUsername(), u.getDisplayName(), bot.getInlinePlaceholder());
    }

    private static String json(JsonNode n) {
        return n == null ? null : n.toString();
    }
}
