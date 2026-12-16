package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.domain.Message;
import ru.spiritus.infrastructure.persistence.JpaMessageRepository;
import ru.spiritus.infrastructure.persistence.entity.MessageJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class MessageRepositoryAdapter implements MessageRepository {
    private static final List<AttachmentKind> MEDIA_KINDS = List.of(
            AttachmentKind.IMAGE, AttachmentKind.VIDEO, AttachmentKind.VOICE,
            AttachmentKind.VIDEO_MESSAGE, AttachmentKind.AUDIO);

    private final JpaMessageRepository jpa;
    private final ru.spiritus.infrastructure.persistence.JpaNotificationRepository notifications;

    public MessageRepositoryAdapter(JpaMessageRepository jpa,
                                    ru.spiritus.infrastructure.persistence.JpaNotificationRepository notifications) {
        this.jpa = jpa;
        this.notifications = notifications;
    }

    @Override public Message save(Message message) {
        return toDomain(jpa.save(toEntity(message)));
    }
    @Override public Optional<Message> findById(UUID id) {
        return jpa.findById(id).map(MessageRepositoryAdapter::toDomain);
    }

    @Override public List<Message> findHistory(UUID chatId, Instant before, Instant after, int limit, Filter filter) {
        String filterName = filter.name();
        List<MessageJpaEntity> rows;
        if (after != null) {
            rows = jpa.findFilteredAfter(chatId, after, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT,
                    PageRequest.of(0, limit));
        } else if (before != null) {
            rows = jpa.findFilteredBefore(chatId, before, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT,
                    PageRequest.of(0, limit));
            rows = rows.reversed();
        } else {
            rows = jpa.findFilteredLatest(chatId, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT,
                    PageRequest.of(0, limit));
            rows = rows.reversed();
        }
        return rows.stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public List<Message> searchByBody(UUID chatId, String normalizedLowerQuery, Instant cursorAt, UUID cursorId, int limit) {
        String pattern = "%" + escapeLike(normalizedLowerQuery) + "%";
        var pageable = PageRequest.of(0, Math.max(1, limit));
        var rows = cursorAt == null
                ? jpa.searchByBody(chatId, pattern, pageable)
                : jpa.searchByBodyAfterCursor(chatId, pattern, cursorAt, cursorId, pageable);
        return rows
                .stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public List<Message> findComments(UUID chatId, UUID postId, Instant cursorAt, UUID cursorId, int limit) {
        var pageable = PageRequest.of(0, Math.max(1, limit));
        var rows = cursorAt == null
                ? jpa.findComments(chatId, postId, pageable)
                : jpa.findCommentsAfterCursor(chatId, postId, cursorAt, cursorId, pageable);
        return rows.stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public long countComments(UUID postId) {
        return jpa.countByParentMessageId(postId);
    }

    @Override public Map<UUID, Long> countCommentsByPostIds(Collection<UUID> postIds) {
        if (postIds == null || postIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countCommentsByPostIds(postIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    @Override public Optional<Message> findLastByChatId(UUID chatId) {
        return jpa.findFirstByChatIdOrderByCreatedAtDescIdDesc(chatId).map(MessageRepositoryAdapter::toDomain);
    }

    @Override public Map<UUID, Message> findLastByChatIds(Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Message> result = new HashMap<>();
        for (MessageJpaEntity row : jpa.findLastCandidatesByChatIds(chatIds)) {
            Message candidate = toDomain(row);
            Message prev = result.get(candidate.getChatId());
            if (prev == null || candidate.getCreatedAt().isAfter(prev.getCreatedAt())
                    || (candidate.getCreatedAt().equals(prev.getCreatedAt()) && candidate.getId().compareTo(prev.getId()) > 0)) {
                result.put(candidate.getChatId(), candidate);
            }
        }
        return result;
    }
    @Override public List<Message> findExpiredSecretMessages(Instant now) {
        return jpa.findByExpiresAtIsNotNullAndExpiresAtLessThanEqualOrderByExpiresAtAsc(now)
                .stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public void delete(Message message) {
        jpa.deleteById(message.getId());
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public void deleteNotificationsByMessageId(UUID messageId) {
        notifications.deleteByMessageId(messageId);
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public int markNotificationsRead(UUID recipientId, UUID chatId, Instant upTo) {
        return notifications.markReadUpTo(recipientId, chatId, upTo);
    }

    @Override public long countUnread(UUID chatId, UUID readerId, Instant lastReadAt) {
        if (lastReadAt == null) {
            return jpa.countByChatIdAndSenderIdNotAndDeletedAtIsNull(chatId, readerId);
        }
        return jpa.countByChatIdAndSenderIdNotAndDeletedAtIsNullAndCreatedAtAfter(chatId, readerId, lastReadAt);
    }

    @Override public Map<UUID, Long> countUnreadByChatIds(UUID readerId, Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadByChatIds(readerId, chatIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    static String escapeLike(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '%' || c == '_') sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    static MessageJpaEntity toEntity(Message m) {
        return new MessageJpaEntity(m.getId(), m.getChatId(), m.getSenderId(), m.getBody(), m.getParentMessageId(),
                m.getForwardedFromMessageId(), m.getForwardedFromUserId(), m.getForwardedFromNickname(),
                m.getNonce(), m.getExpiresAt(),
                m.getCreatedAt(), m.getEditedAt(), m.getDeletedAt(), m.getReplyToMessageId());
    }
    static Message toDomain(MessageJpaEntity e) {
        return new Message(e.getId(), e.getChatId(), e.getSenderId(), e.getBody(), e.getParentMessageId(),
                e.getForwardedFromMessageId(), e.getForwardedFromUserId(), e.getForwardedFromNickname(),
                e.getNonce(), e.getExpiresAt(),
                e.getCreatedAt(), e.getEditedAt(), e.getDeletedAt(), e.getReplyToMessageId());
    }
}
