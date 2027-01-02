package ru.spiritus.application.service;

import org.springframework.stereotype.Component;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ChatRestrictionRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatRestriction;
import ru.spiritus.domain.ChatRestriction.Kind;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * #752: проверка ограничений участника (Bot API restrictChatMember). Только GROUP/CHANNEL — в DIRECT/SECRET
 * запрос в БД не делается (горячий путь отправки). Истёкшее ограничение снимается лениво, как chat_bans.
 * Проверка идёт после проверки роли/права писать в канал, а не вместо неё.
 */
@Component
public class ChatRestrictionPolicy {
    private final ChatRestrictionRepository repository;
    private final ChatRepository chatRepository;

    public ChatRestrictionPolicy(ChatRestrictionRepository repository, ChatRepository chatRepository) {
        this.repository = repository;
        this.chatRepository = chatRepository;
    }

    /** 403 "restricted: ...", если действие запрещено; чат уже загружен вызывающим. */
    public void require(Chat chat, UUID userId, Kind kind) {
        require(chat, userId, kind, Instant.now());
    }

    void require(Chat chat, UUID userId, Kind kind, Instant now) {
        if (!chat.isGroup() && !chat.isChannel()) return;
        Optional<ChatRestriction> active = findActive(chat.getId(), userId, now);
        if (active.isPresent() && !active.get().allows(kind)) {
            throw ApiException.forbidden("restricted: " + reason(kind));
        }
    }

    /** То же по id чата (один лишний запрос — для редких путей). */
    public void require(UUID chatId, UUID userId, Kind kind) {
        Chat chat = chatRepository.findChatById(chatId).orElse(null);
        if (chat != null) require(chat, userId, kind);
    }

    /** Действующее ограничение; истёкшее удаляется. */
    public Optional<ChatRestriction> findActive(UUID chatId, UUID userId, Instant now) {
        ChatRestriction r = repository.find(chatId, userId).orElse(null);
        if (r == null) return Optional.empty();
        if (!r.isActive(now)) {
            repository.delete(chatId, userId);
            return Optional.empty();
        }
        return Optional.of(r);
    }

    static String reason(Kind kind) {
        return switch (kind) {
            case MESSAGE -> "you are not allowed to send messages in this chat";
            case MEDIA -> "you are not allowed to send media in this chat";
            case POLLS -> "you are not allowed to send polls in this chat";
            case OTHER -> "you are not allowed to send stickers and GIFs in this chat";
        };
    }
}
