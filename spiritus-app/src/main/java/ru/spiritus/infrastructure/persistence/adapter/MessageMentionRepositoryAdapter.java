package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.MessageMentionRepository;
import ru.spiritus.domain.MessageMention;
import ru.spiritus.infrastructure.persistence.JpaMessageMentionRepository;
import ru.spiritus.infrastructure.persistence.entity.MessageMentionJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Адаптер упоминаний (#25): полная замена набора на сообщение, счётчик непрочитанных. */
@Repository
public class MessageMentionRepositoryAdapter implements MessageMentionRepository {
    private final JpaMessageMentionRepository jpa;

    public MessageMentionRepositoryAdapter(JpaMessageMentionRepository jpa) {
        this.jpa = jpa;
    }

    @Override @Transactional
    public void replaceForMessage(UUID messageId, Collection<UUID> userIds, Instant at) {
        jpa.deleteByMessageId(messageId);
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        Instant when = at == null ? Instant.now() : at;
        for (UUID userId : new LinkedHashSet<>(userIds)) {
            if (userId != null) {
                jpa.save(new MessageMentionJpaEntity(UUID.randomUUID(), messageId, userId, when));
            }
        }
    }

    @Override public List<MessageMention> findByMessageId(UUID messageId) {
        return jpa.findByMessageId(messageId).stream()
                .map(MessageMentionRepositoryAdapter::toDomain).toList();
    }

    @Override public long countUnreadMentions(UUID chatId, UUID userId, Instant lastReadAt) {
        return lastReadAt == null
                ? jpa.countUnreadMentionsAll(chatId, userId)
                : jpa.countUnreadMentionsAfter(chatId, userId, lastReadAt);
    }

    @Override public Map<UUID, Long> countUnreadMentionsByChatIds(UUID userId, Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadMentionsByChatIds(userId, chatIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    @Override public Map<UUID, Long> countUnreadForumMentionsByChatIds(UUID userId, Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadForumMentionsByChatIds(userId, chatIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    static MessageMention toDomain(MessageMentionJpaEntity e) {
        return new MessageMention(e.getId(), e.getMessageId(), e.getUserId(), e.getCreatedAt());
    }
}
