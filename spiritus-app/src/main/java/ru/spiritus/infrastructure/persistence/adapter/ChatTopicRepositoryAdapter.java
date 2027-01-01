package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ChatTopicRepository;
import ru.spiritus.domain.ChatTopic;
import ru.spiritus.domain.Message;
import ru.spiritus.infrastructure.persistence.JpaChatTopicRepository;
import ru.spiritus.infrastructure.persistence.JpaMessageRepository;
import ru.spiritus.infrastructure.persistence.JpaPinnedMessageRepository;
import ru.spiritus.infrastructure.persistence.JpaTopicReadRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatTopicJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.TopicMuteJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.TopicReadJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ChatTopicRepositoryAdapter implements ChatTopicRepository {
    private final JpaChatTopicRepository topics;
    private final JpaTopicReadRepository reads;
    private final ru.spiritus.infrastructure.persistence.JpaTopicMuteRepository mutes;
    private final JpaMessageRepository messages;
    private final JpaPinnedMessageRepository pinned;
    private final ru.spiritus.infrastructure.persistence.JpaNotificationRepository notifications;

    public ChatTopicRepositoryAdapter(JpaChatTopicRepository topics, JpaTopicReadRepository reads,
                                      ru.spiritus.infrastructure.persistence.JpaTopicMuteRepository mutes,
                                      JpaMessageRepository messages, JpaPinnedMessageRepository pinned,
                                      ru.spiritus.infrastructure.persistence.JpaNotificationRepository notifications) {
        this.topics = topics;
        this.reads = reads;
        this.mutes = mutes;
        this.messages = messages;
        this.pinned = pinned;
        this.notifications = notifications;
    }

    @Override @Transactional
    public ChatTopic save(ChatTopic topic) {
        if (topic.getThreadNum() == null) {
            if (topic.isGeneral()) {
                topic.assignThreadNum(1L);
            } else {
                topics.lockChat(topic.getChatId());
                topic.assignThreadNum(topics.maxThreadNum(topic.getChatId()) + 1);
            }
        }
        return toDomain(topics.save(toEntity(topic)));
    }

    @Override public Optional<ChatTopic> findById(UUID topicId) {
        return topics.findByIdAndDeletedAtIsNull(topicId).map(ChatTopicRepositoryAdapter::toDomain);
    }

    @Override public Optional<ChatTopic> findGeneral(UUID chatId) {
        return topics.findFirstByChatIdAndGeneralTrue(chatId).map(ChatTopicRepositoryAdapter::toDomain);
    }

    @Override public List<ChatTopic> findByChatId(UUID chatId) {
        return topics.findByChatIdAndDeletedAtIsNull(chatId).stream().map(ChatTopicRepositoryAdapter::toDomain)
                .sorted(Comparator.comparing(ChatTopic::isGeneral).reversed()
                        .thenComparing(Comparator.comparing(
                                (ChatTopic t) -> t.getLastMessageAt() != null ? t.getLastMessageAt() : t.getCreatedAt()).reversed()))
                .toList();
    }

    @Override @Transactional
    public void deleteTopic(ChatTopic topic, Instant now) {
        UUID tid = topic.getId();
        pinned.findById(topic.getChatId()).flatMap(p -> messages.findById(p.getMessageId()))
                .filter(m -> tid.equals(m.getTopicId()))
                .ifPresent(m -> pinned.deleteById(topic.getChatId()));
        messages.softDeleteTopicMessages(tid, now);
        reads.deleteByTopicId(tid);
        mutes.deleteByTopicId(tid);
        // Тема помечается удалённой, а не удаляется физически: FK SET NULL отвязал бы мягко удалённые сообщения в General.
        topics.findById(tid).ifPresent(e -> { e.markDeleted(now); topics.save(e); });
    }

    @Override public Optional<Instant> findReadAt(UUID topicId, UUID userId) {
        return reads.findById(new TopicReadJpaEntity.Key(topicId, userId)).map(TopicReadJpaEntity::getLastReadAt);
    }

    @Override @Transactional
    public void saveReadAt(UUID topicId, UUID userId, Instant at) {
        Optional<TopicReadJpaEntity> existing = reads.findById(new TopicReadJpaEntity.Key(topicId, userId));
        if (existing.isPresent() && !at.isAfter(existing.get().getLastReadAt())) return;
        reads.save(new TopicReadJpaEntity(topicId, userId, at));
    }

    @Override public Map<UUID, Instant> findReadAts(Collection<UUID> topicIds, UUID userId) {
        if (topicIds == null || topicIds.isEmpty()) return Map.of();
        Map<UUID, Instant> out = new HashMap<>();
        for (TopicReadJpaEntity r : reads.findByUserIdAndTopicIdIn(userId, topicIds)) out.put(r.getTopicId(), r.getLastReadAt());
        return out;
    }

    @Override public Map<UUID, Instant> mutedUntilByTopic(Collection<UUID> topicIds, UUID userId) {
        if (topicIds == null || topicIds.isEmpty()) return Map.of();
        Map<UUID, Instant> out = new HashMap<>();
        for (var m : mutes.findByUserIdAndTopicIdIn(userId, topicIds)) out.put(m.getTopicId(), m.getMutedUntil());
        return out;
    }

    @Override @Transactional
    public void setMute(UUID topicId, UUID userId, Instant mutedUntil) {
        var key = new TopicMuteJpaEntity.Key(topicId, userId);
        if (mutedUntil == null) {
            if (mutes.existsById(key)) mutes.deleteById(key);
        } else {
            mutes.save(new TopicMuteJpaEntity(topicId, userId, mutedUntil));
        }
    }

    @Override public Map<UUID, Message> findLastMessages(UUID chatId, List<ChatTopic> chatTopics) {
        Map<UUID, Message> out = new HashMap<>();
        var one = org.springframework.data.domain.PageRequest.of(0, 1);
        for (ChatTopic t : chatTopics) {
            var rows = t.isGeneral() ? messages.findLastInGeneral(chatId, one) : messages.findLastInTopic(chatId, t.getId(), one);
            if (!rows.isEmpty()) out.put(t.getId(), MessageRepositoryAdapter.toDomain(rows.get(0)));
        }
        return out;
    }

    @Override @Transactional
    public void touchLastMessage(UUID topicId, Instant at) {
        topics.touchLastMessage(topicId, at);
    }

    @Override public Map<UUID, Long> countUnread(UUID chatId, UUID userId, UUID generalTopicId, Instant chatLastReadAt,
                                                 Instant generalReadAt) {
        Instant base = chatLastReadAt == null ? Instant.EPOCH : chatLastReadAt;
        Map<UUID, Long> out = new HashMap<>();
        for (Object[] row : messages.countUnreadByTopics(chatId, userId, base)) {
            out.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        if (generalTopicId != null) {
            Instant after = generalReadAt != null && generalReadAt.isAfter(base) ? generalReadAt : base;
            out.put(generalTopicId, messages.countUnreadInGeneral(chatId, userId, after));
        }
        return out;
    }

    @Override @Transactional
    public int markNotificationsRead(UUID userId, UUID chatId, UUID topicId, boolean general, Instant upTo) {
        return general ? notifications.markGeneralReadUpTo(userId, chatId, upTo)
                : notifications.markTopicReadUpTo(userId, chatId, topicId, upTo);
    }

    static ChatTopicJpaEntity toEntity(ChatTopic t) {
        return new ChatTopicJpaEntity(t.getId(), t.getChatId(), t.getTitle(), t.getIconColor(), t.getIconEmoji(),
                t.getCreatedBy(), t.getCreatedAt(), t.getClosedAt(), t.isGeneral(), t.getLastMessageAt(),
                t.getThreadNum() == null ? 0L : t.getThreadNum());
    }

    static ChatTopic toDomain(ChatTopicJpaEntity e) {
        return new ChatTopic(e.getId(), e.getChatId(), e.getTitle(), e.getIconColor(), e.getIconEmoji(),
                e.getCreatedBy(), e.getCreatedAt(), e.getClosedAt(), e.isGeneral(), e.getLastMessageAt(), e.getThreadNum());
    }
}
