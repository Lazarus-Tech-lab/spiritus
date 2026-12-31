package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.MessageMentionJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JpaMessageMentionRepository extends JpaRepository<MessageMentionJpaEntity, UUID> {
    List<MessageMentionJpaEntity> findByMessageId(UUID messageId);

    @Modifying
    @Query("delete from MessageMentionJpaEntity mm where mm.messageId = :messageId")
    int deleteByMessageId(@Param("messageId") UUID messageId);

    // Счётчик непрочитанных упоминаний (#25): отдельные запросы на случай lastReadAt == null —
    // PostgreSQL не определяет тип null-параметра в ":lastReadAt is null or ..." (как в JpaMessageRepository).
    @Query("""
            select count(mm) from MessageMentionJpaEntity mm, MessageJpaEntity m
            where mm.messageId = m.id and mm.userId = :userId and m.chatId = :chatId
              and m.deletedAt is null and m.senderId <> :userId
            """)
    long countUnreadMentionsAll(@Param("chatId") UUID chatId, @Param("userId") UUID userId);

    @Query("""
            select count(mm) from MessageMentionJpaEntity mm, MessageJpaEntity m
            where mm.messageId = m.id and mm.userId = :userId and m.chatId = :chatId
              and m.deletedAt is null and m.senderId <> :userId and m.createdAt > :lastReadAt
            """)
    long countUnreadMentionsAfter(@Param("chatId") UUID chatId, @Param("userId") UUID userId,
                                  @Param("lastReadAt") Instant lastReadAt);

    /** Батч непрочитанных упоминаний: lastReadAt берётся из участника (один запрос на все чаты). */
    @Query("""
            select m.chatId, count(mm) from MessageMentionJpaEntity mm, MessageJpaEntity m, ChatParticipantJpaEntity p
            where mm.messageId = m.id and mm.userId = :userId and m.chatId in :chatIds
              and p.chatId = m.chatId and p.userId = :userId
              and m.deletedAt is null and m.senderId <> :userId
              and (p.lastReadAt is null or m.createdAt > p.lastReadAt)
            group by m.chatId
            """)
    List<Object[]> countUnreadMentionsByChatIds(@Param("userId") UUID userId, @Param("chatIds") Collection<UUID> chatIds);

    /**
     * #677: то же для форумов — упоминание прочитано, если оно не новее прочтения своей темы
     * (topic_id null — General), по тем же правилам, что {@code countUnreadForumByChatIds}.
     */
    @Query("""
            select m.chatId, count(mm) from MessageMentionJpaEntity mm, MessageJpaEntity m, ChatParticipantJpaEntity p
            where mm.messageId = m.id and mm.userId = :userId and m.chatId in :chatIds
              and p.chatId = m.chatId and p.userId = :userId
              and m.deletedAt is null and m.senderId <> :userId
              and (p.lastReadAt is null or m.createdAt > p.lastReadAt)
              and not exists (
                select 1 from TopicReadJpaEntity r
                where r.userId = :userId and r.lastReadAt >= m.createdAt
                  and (r.topicId = m.topicId
                       or (m.topicId is null and r.topicId in (
                            select g.id from ChatTopicJpaEntity g where g.chatId = m.chatId and g.general = true))))
            group by m.chatId
            """)
    List<Object[]> countUnreadForumMentionsByChatIds(@Param("userId") UUID userId, @Param("chatIds") Collection<UUID> chatIds);
}
