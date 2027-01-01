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
    private final ru.spiritus.infrastructure.persistence.JpaPinnedMessageRepository pinned;
    private final ru.spiritus.infrastructure.persistence.JpaMessageSendDedupRepository dedup;
    private final ru.spiritus.infrastructure.persistence.JpaChatRepository chats;

    public MessageRepositoryAdapter(JpaMessageRepository jpa,
                                    ru.spiritus.infrastructure.persistence.JpaNotificationRepository notifications,
                                    ru.spiritus.infrastructure.persistence.JpaPinnedMessageRepository pinned,
                                    ru.spiritus.infrastructure.persistence.JpaMessageSendDedupRepository dedup,
                                    ru.spiritus.infrastructure.persistence.JpaChatRepository chats) {
        this.chats = chats;
        this.jpa = jpa;
        this.notifications = notifications;
        this.pinned = pinned;
        this.dedup = dedup;
    }

    /**
     * #690: chat_seq выдаётся при первом insert из счётчика chats.message_seq (строка чата блокируется UPDATE-ом
     * до конца транзакции — номера монотонны и без дыр при откате). У существующего сообщения номер сохраняется.
     */
    @Override @org.springframework.transaction.annotation.Transactional
    public Message save(Message message) {
        Long seq = message.getChatSeq();
        if (seq == null) {
            var existing = jpa.findById(message.getId());
            seq = existing.isPresent() ? existing.get().getChatSeq() : nextChatSeq(message.getChatId());
        }
        return toDomain(jpa.save(toEntity(message).withBotFields(seq, message.getReplyMarkup()).withViaBotId(message.getViaBotId())));
    }

    private long nextChatSeq(UUID chatId) {
        if (chats.bumpMessageSeq(chatId) > 0) {
            Long v = chats.currentMessageSeq(chatId);
            if (v != null) return v;
        }
        return jpa.maxChatSeq(chatId) + 1; // строки чата нет (синтетические данные) — не падаем
    }
    @Override public Optional<Message> findById(UUID id) {
        return jpa.findById(id).map(MessageRepositoryAdapter::toDomain);
    }

    @Override public List<Message> findAllById(java.util.Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return jpa.findAllById(ids).stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public List<Message> findHistory(UUID chatId, Instant before, Instant after, int limit, Filter filter,
                                               TopicScope scope, UUID topicId) {
        String topicMode = scope.name();
        UUID tid = topicId == null ? new UUID(0, 0) : topicId;
        String filterName = filter.name();
        List<MessageJpaEntity> rows;
        if (after != null) {
            rows = jpa.findFilteredAfter(chatId, after, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT, topicMode, tid,
                    PageRequest.of(0, limit));
        } else if (before != null) {
            rows = jpa.findFilteredBefore(chatId, before, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT, topicMode, tid,
                    PageRequest.of(0, limit));
            rows = rows.reversed();
        } else {
            rows = jpa.findFilteredLatest(chatId, filterName, MEDIA_KINDS, AttachmentKind.DOCUMENT, topicMode, tid,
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

    @Override public List<Message> findChannelComments(UUID chatId, Instant cursorAt, UUID cursorId, int limit) {
        var pageable = PageRequest.of(0, Math.max(1, limit));
        var rows = cursorAt == null
                ? jpa.findChannelComments(chatId, pageable)
                : jpa.findChannelCommentsAfterCursor(chatId, cursorAt, cursorId, pageable);
        return rows.stream().map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override public Map<UUID, Message> findLastCommentsByChatIds(Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Message> result = new HashMap<>();
        for (var e : jpa.findLastCommentCandidatesByChatIds(chatIds)) {
            result.merge(e.getChatId(), toDomain(e), (a, b) -> a.getId().compareTo(b.getId()) >= 0 ? a : b);
        }
        return result;
    }

    @Override public Map<UUID, Map<UUID, Long>> countUnreadCommentsByChatIds(UUID readerId, Collection<UUID> chatIds) {
        if (readerId == null || chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Map<UUID, Long>> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadCommentsByChatIds(readerId, chatIds)) {
            result.computeIfAbsent((UUID) row[0], k -> new HashMap<>()).put((UUID) row[1], ((Number) row[2]).longValue());
        }
        return result;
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

    @Override public Map<UUID, Long> countUnreadCommentsAll(UUID readerId, Collection<UUID> postIds) {
        if (readerId == null || postIds == null || postIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadCommentsAll(readerId, postIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    @Override public Map<UUID, Long> countUnreadCommentsAfterRead(UUID readerId, Collection<UUID> postIds) {
        if (readerId == null || postIds == null || postIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadCommentsAfterRead(readerId, postIds)) {
            result.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return result;
    }

    @Override public Optional<Message> findByChatSeq(UUID chatId, long chatSeq) {
        return jpa.findFirstByChatIdAndChatSeq(chatId, chatSeq).map(MessageRepositoryAdapter::toDomain);
    }

    @Override public Optional<Message> findLastByChatId(UUID chatId) {
        return jpa.findFirstByChatIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(chatId).map(MessageRepositoryAdapter::toDomain);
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
    @Override public List<Message> findExpiredSecretMessages(Instant now, int limit) {
        return jpa.findByExpiresAtIsNotNullAndExpiresAtLessThanEqualOrderByExpiresAtAsc(now, org.springframework.data.domain.PageRequest.of(0, limit))
                .stream().map(MessageRepositoryAdapter::toDomain).toList();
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

    // ---- #7: закреплённое сообщение чата ----

    @Override public Optional<Message> findPinnedMessage(UUID chatId) {
        return pinned.findById(chatId).flatMap(p -> jpa.findById(p.getMessageId())).map(MessageRepositoryAdapter::toDomain);
    }

    @Override public Map<UUID, Message> findPinnedMessagesByChatIds(Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        List<ru.spiritus.infrastructure.persistence.entity.PinnedMessageJpaEntity> rows = pinned.findByChatIdIn(chatIds);
        if (rows.isEmpty()) return Map.of();
        Map<UUID, ru.spiritus.infrastructure.persistence.entity.PinnedMessageJpaEntity> byChat = rows.stream()
                .collect(java.util.stream.Collectors.toMap(r -> r.getChatId(), r -> r));
        Map<UUID, Message> out = new HashMap<>();
        jpa.findAllById(byChat.values().stream().map(r -> r.getMessageId()).toList())
                .forEach(m -> out.put(m.getChatId(), toDomain(m)));
        return out;
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public void pinMessage(UUID chatId, UUID messageId, UUID pinnedBy, Instant at) {
        pinned.deleteById(chatId);
        pinned.save(new ru.spiritus.infrastructure.persistence.entity.PinnedMessageJpaEntity(chatId, messageId, pinnedBy, at));
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public void unpinMessage(UUID chatId) {
        pinned.deleteById(chatId);
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public int softDeleteAllInChat(UUID chatId, Instant now) {
        return jpa.softDeleteAllInChat(chatId, now);
    }

    @Override public List<Message> findAllInChat(UUID chatId, int limit) {
        return jpa.findAllInChat(chatId, org.springframework.data.domain.PageRequest.of(0, limit)).stream()
                .map(MessageRepositoryAdapter::toDomain).toList();
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public int deleteNotificationsByChatId(UUID chatId) {
        notifications.deleteByChatId(chatId);
        return 0;
    }

    // ---- #31: идемпотентность очереди исходящих (B8) ----

    @Override public Optional<Message> findByClientNonce(UUID senderId, UUID chatId, String clientNonce) {
        return dedup.findFirstBySenderIdAndChatIdAndClientNonce(senderId, chatId, clientNonce)
                .flatMap(d -> jpa.findById(d.getMessageId()))
                .map(MessageRepositoryAdapter::toDomain);
    }

    @Override public boolean existsFromOtherSender(UUID chatId, UUID senderId) {
        return jpa.existsByChatIdAndSenderIdNot(chatId, senderId);
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public void saveClientNonce(UUID senderId, UUID chatId, String clientNonce, UUID messageId) {
        dedup.save(new ru.spiritus.infrastructure.persistence.entity.MessageSendDedupJpaEntity(
                UUID.randomUUID(), senderId, chatId, clientNonce, messageId, java.time.Instant.now()));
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

    @Override public Map<UUID, Long> countUnreadForumByChatIds(UUID readerId, Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return Map.of();
        Map<UUID, Long> result = new HashMap<>();
        for (Object[] row : jpa.countUnreadForumByChatIds(readerId, chatIds)) {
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
                m.getCreatedAt(), m.getEditedAt(), m.getDeletedAt(), m.getReplyToMessageId(),
                m.getQuoteText(), m.getQuoteOffset(), m.getTopicId(), m.getContactUserId());
    }
    static Message toDomain(MessageJpaEntity e) {
        return new Message(e.getId(), e.getChatId(), e.getSenderId(), e.getBody(), e.getParentMessageId(),
                e.getForwardedFromMessageId(), e.getForwardedFromUserId(), e.getForwardedFromNickname(),
                e.getNonce(), e.getExpiresAt(),
                e.getCreatedAt(), e.getEditedAt(), e.getDeletedAt(), e.getReplyToMessageId(),
                e.getQuoteText(), e.getQuoteOffset(), e.getTopicId(), e.getContactUserId())
                .withBotFields(e.getChatSeq(), e.getReplyMarkup()).withViaBotId(e.getViaBotId());
    }
}
