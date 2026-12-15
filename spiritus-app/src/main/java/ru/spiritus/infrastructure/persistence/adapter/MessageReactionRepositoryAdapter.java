package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.MessageReactionRepository;
import ru.spiritus.domain.MessageReaction;
import ru.spiritus.infrastructure.persistence.JpaMessageReactionRepository;
import ru.spiritus.infrastructure.persistence.entity.MessageReactionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class MessageReactionRepositoryAdapter implements MessageReactionRepository {
    private final JpaMessageReactionRepository jpa;

    public MessageReactionRepositoryAdapter(JpaMessageReactionRepository jpa) { this.jpa = jpa; }

    @Override public Optional<MessageReaction> find(UUID messageId, UUID userId) {
        return jpa.findByMessageIdAndUserId(messageId, userId).map(MessageReactionRepositoryAdapter::toDomain);
    }

    @Override @Transactional
    public MessageReaction save(MessageReaction r) {
        // Одна реакция на пользователя: обновляем существующую строку, иначе вставляем.
        MessageReactionJpaEntity entity = jpa.findByMessageIdAndUserId(r.getMessageId(), r.getUserId())
                .map(old -> new MessageReactionJpaEntity(old.getId(), r.getMessageId(), r.getUserId(), r.getEmoji(), r.getCreatedAt()))
                .orElseGet(() -> toEntity(r));
        return toDomain(jpa.save(entity));
    }

    @Override @Transactional
    public void delete(UUID messageId, UUID userId) {
        jpa.deleteByMessageIdAndUserId(messageId, userId);
    }

    @Override public List<MessageReaction> findByMessageId(UUID messageId) {
        return jpa.findByMessageIdOrderByCreatedAtAsc(messageId).stream().map(MessageReactionRepositoryAdapter::toDomain).toList();
    }

    @Override public List<MessageReaction> findByMessageIds(Collection<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        return jpa.findByMessageIdInOrderByCreatedAtAsc(messageIds).stream().map(MessageReactionRepositoryAdapter::toDomain).toList();
    }

    static MessageReactionJpaEntity toEntity(MessageReaction r) {
        return new MessageReactionJpaEntity(r.getId(), r.getMessageId(), r.getUserId(), r.getEmoji(), r.getCreatedAt());
    }
    static MessageReaction toDomain(MessageReactionJpaEntity e) {
        return new MessageReaction(e.getId(), e.getMessageId(), e.getUserId(), e.getEmoji(), e.getCreatedAt());
    }
}
