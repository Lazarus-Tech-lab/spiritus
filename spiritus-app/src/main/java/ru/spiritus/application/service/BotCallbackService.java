package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.RateLimiter;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * #690: нажатие inline-кнопки. SYSTEM-автор — {@link SystemCallbackHandler}; BOT — событие в RabbitMQ и ожидание
 * ответа из очереди {@code bot-callback-answers} (для сообщения «via @bot», #700, адресат — via-бот, а не автор-человек) (реестр ожиданий в памяти, один инстанс app). Нет ответа за
 * таймаут (10 с) — пустой ответ {@code {}}. Поток запроса не блокируется (CompletableFuture).
 */
@Service
public class BotCallbackService {
    private static final Logger log = LoggerFactory.getLogger(BotCallbackService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    public static final int MAX_DATA_LENGTH = 64;

    /** Ответ на нажатие: текст (тост или alert), ссылка; всё необязательно. */
    public record Answer(String text, boolean showAlert, String url) {
        public static final Answer EMPTY = new Answer(null, false, null);
    }

    private final MessageService messages;
    private final UserRepository users;
    private final BotUpdatePublisher publisher;
    private final List<SystemCallbackHandler> systemHandlers;
    private final RateLimiter limiter;
    private final long timeoutMs;
    private final int ratePerSecond;
    private final int ratePerMinute;
    private final Map<UUID, CompletableFuture<Answer>> pending = new ConcurrentHashMap<>();

    public BotCallbackService(MessageService messages, UserRepository users, BotUpdatePublisher publisher,
                              List<SystemCallbackHandler> systemHandlers,
                              RateLimiter limiter,
                              @Value("${spiritus.bots.callback-timeout-ms:10000}") long timeoutMs,
                              @Value("${spiritus.bots.callback-rate-per-second:5}") int ratePerSecond,
                              @Value("${spiritus.bots.callback-rate-per-minute:60}") int ratePerMinute) {
        this.messages = messages;
        this.users = users;
        this.publisher = publisher;
        this.systemHandlers = systemHandlers;
        this.limiter = limiter;
        this.timeoutMs = timeoutMs;
        this.ratePerSecond = ratePerSecond;
        this.ratePerMinute = ratePerMinute;
    }

    public CompletableFuture<Answer> callback(UUID userId, UUID sessionId, UUID chatId, UUID messageId, String data) {
        if (data == null || data.isEmpty() || data.length() > MAX_DATA_LENGTH) {
            throw ApiException.validation("data must be 1.." + MAX_DATA_LENGTH + " characters");
        }
        if (!limiter.tryAcquire("callback:" + userId + ":s", ratePerSecond, Duration.ofSeconds(1))
                || !limiter.tryAcquire("callback:" + userId + ":m", ratePerMinute, Duration.ofMinutes(1))) {
            throw ApiException.tooManyRequests();
        }
        Message message = messages.getMessage(userId, chatId, messageId); // 403/404
        // Удалённое сообщение: разметка в БД остаётся, но кнопки клиенту уже не показываются.
        if (message.isDeleted()) throw ApiException.notFound("message not found");
        // #700: сообщение «via @bot» написал человек, но кнопки принадлежат боту — callback уходит via-боту.
        UUID ownerId = message.getViaBotId() != null ? message.getViaBotId() : message.getSenderId();
        User author = users.findById(ownerId).orElseThrow(() -> ApiException.notFound("message not found"));
        if (author.isHuman()) throw ApiException.validation("message has no buttons");
        if (!hasCallbackButton(message.getReplyMarkup(), data)) {
            throw ApiException.validation("message has no button with this callback_data");
        }
        if (author.isSystem()) {
            for (SystemCallbackHandler h : systemHandlers) {
                if (h.supports(author, message)) {
                    Answer a = h.handle(userId, author, message, data, sessionId);
                    return CompletableFuture.completedFuture(a == null ? Answer.EMPTY : a);
                }
            }
            return CompletableFuture.completedFuture(Answer.EMPTY);
        }
        UUID callbackId = UUID.randomUUID();
        CompletableFuture<Answer> future = new CompletableFuture<>();
        pending.put(callbackId, future);
        // таймаут: ожидание снимается, ответ клиенту — пустой {}
        CompletableFuture<Answer> result = future.orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .handle((a, e) -> {
                    pending.remove(callbackId);
                    return a == null ? Answer.EMPTY : a;
                });
        try {
            publisher.publishCallbackQuery(new BotUpdatePublisher.CallbackQuery(callbackId, author.getId(), userId,
                    chatId, messageId, message.getChatSeq() == null ? 0L : message.getChatSeq(), data, Instant.now()));
        } catch (RuntimeException e) {
            log.warn("failed to publish callback_query for bot {}: {}", author.getId(), e.getMessage());
            future.complete(Answer.EMPTY);
        }
        return result;
    }

    /** Ответ бота из очереди {@code bot-callback-answers}; неизвестный/просроченный callbackId игнорируется. */
    public void complete(UUID callbackId, Answer answer) {
        CompletableFuture<Answer> f = callbackId == null ? null : pending.remove(callbackId);
        if (f != null) f.complete(answer == null ? Answer.EMPTY : answer);
    }

    /** Есть ли в inline_keyboard кнопка с таким callback_data. */
    static boolean hasCallbackButton(String replyMarkup, String data) {
        if (replyMarkup == null || replyMarkup.isBlank()) return false;
        try {
            JsonNode rows = JSON.readTree(replyMarkup).path("inline_keyboard");
            if (!rows.isArray()) return false;
            for (JsonNode row : rows) {
                if (!row.isArray()) continue;
                for (JsonNode button : row) {
                    JsonNode cd = button.get("callback_data");
                    if (cd != null && cd.isTextual() && cd.asText().equals(data)) return true;
                }
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return false;
        }
        return false;
    }
}
