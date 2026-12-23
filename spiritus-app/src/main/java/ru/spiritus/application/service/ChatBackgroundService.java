package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatBackgroundRepository;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.ChatBackground;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * #318: фоны чатов пользователя — общий (chatId null) и свой для каждого чата. Личная настройка:
 * собеседник её не видит. Изменение рассылает user.updated — другие устройства пользователя
 * перечитывают фоны (синхронизация).
 */
@Service
public class ChatBackgroundService {
    private static final Pattern TYPE = Pattern.compile("\"type\"\\s*:\\s*\"(color|gradient|image)\"");

    private final ChatBackgroundRepository backgrounds;
    private final ChatRepository chatRepository;
    private final MessageEventPublisher eventPublisher;

    public ChatBackgroundService(ChatBackgroundRepository backgrounds, ChatRepository chatRepository, MessageEventPublisher eventPublisher) {
        this.backgrounds = backgrounds;
        this.chatRepository = chatRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public List<ChatBackground> list(UUID userId) { return backgrounds.findByUser(userId); }

    /** Задать фон: chatId null — общий; для чата — только участнику. */
    @Transactional
    public ChatBackground set(UUID userId, UUID chatId, String spec) {
        validate(spec);
        if (chatId != null) chatRepository.findParticipant(chatId, userId).orElseThrow(() -> ApiException.notFound("chat"));
        Instant now = Instant.now();
        ChatBackground saved = backgrounds.find(userId, chatId)
                .map(b -> { b.update(spec.trim(), now); return backgrounds.save(b); })
                .orElseGet(() -> backgrounds.save(ChatBackground.create(userId, chatId, spec.trim(), now)));
        publish(userId);
        return saved;
    }

    /** Сбросить фон: для чата — вернуть общий; общий — фон темы. */
    @Transactional
    public void reset(UUID userId, UUID chatId) {
        backgrounds.delete(userId, chatId);
        publish(userId);
    }

    /** Сервер не разбирает формат клиента — только размер, JSON-объект и известный тип. */
    static void validate(String spec) {
        if (spec == null || spec.isBlank()) throw ApiException.validation("spec is required");
        String s = spec.trim();
        if (s.length() > ChatBackground.MAX_SPEC_LENGTH) throw ApiException.validation("spec is too long");
        if (!s.startsWith("{") || !s.endsWith("}") || !TYPE.matcher(s).find()) throw ApiException.validation("spec must be a background object with type color, gradient or image");
    }

    private void publish(UUID userId) {
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.USER_UPDATED, null, userId, null, Instant.now()));
    }
}
