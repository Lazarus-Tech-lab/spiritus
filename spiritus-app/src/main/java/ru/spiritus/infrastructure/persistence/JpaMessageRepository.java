package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.infrastructure.persistence.entity.MessageJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaMessageRepository extends JpaRepository<MessageJpaEntity, UUID> {

    /** #748: сообщение по message_id Bot API (= chat_seq). */
    java.util.Optional<MessageJpaEntity> findFirstByChatIdAndChatSeq(UUID chatId, Long chatSeq);

    /** #696: есть сообщение в чате от другого отправителя. */
    boolean existsByChatIdAndSenderIdNot(UUID chatId, UUID senderId);

    /** #690: запасной путь выдачи chat_seq, если строки чата нет. */
    @Query("select coalesce(max(m.chatSeq), 0) from MessageJpaEntity m where m.chatId = :chatId")
    long maxChatSeq(@org.springframework.data.repository.query.Param("chatId") UUID chatId);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.createdAt > :after
            and (:topicMode = 'ALL' or (:topicMode = 'GENERAL' and m.topicId is null) or (:topicMode = 'TOPIC' and m.topicId = :topicId))
            and not exists (select 1 from ChatTopicJpaEntity t where t.id = m.topicId and t.deletedAt is not null)
            and (:filter = 'NONE'
                           or (:filter = 'MEDIA' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind in :mediaKinds))
                           or (:filter = 'DOCUMENTS' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind = :documentKind))
                           or (:filter = 'LINKS' and m.body is not null and (lower(m.body) like '%http://%' or lower(m.body) like '%https://%')))
            order by m.createdAt asc, m.id asc
            """)
    List<MessageJpaEntity> findFilteredAfter(@Param("chatId") UUID chatId, @Param("after") Instant after,
                                             @Param("filter") String filter,
                                             @Param("mediaKinds") List<AttachmentKind> mediaKinds,
                                             @Param("documentKind") AttachmentKind documentKind,
                                             @Param("topicMode") String topicMode,
                                             @Param("topicId") UUID topicId,
                                             Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.createdAt < :before
            and (:topicMode = 'ALL' or (:topicMode = 'GENERAL' and m.topicId is null) or (:topicMode = 'TOPIC' and m.topicId = :topicId))
            and not exists (select 1 from ChatTopicJpaEntity t where t.id = m.topicId and t.deletedAt is not null)
            and (:filter = 'NONE'
                           or (:filter = 'MEDIA' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind in :mediaKinds))
                           or (:filter = 'DOCUMENTS' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind = :documentKind))
                           or (:filter = 'LINKS' and m.body is not null and (lower(m.body) like '%http://%' or lower(m.body) like '%https://%')))
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findFilteredBefore(@Param("chatId") UUID chatId, @Param("before") Instant before,
                                              @Param("filter") String filter,
                                              @Param("mediaKinds") List<AttachmentKind> mediaKinds,
                                              @Param("documentKind") AttachmentKind documentKind,
                                             @Param("topicMode") String topicMode,
                                             @Param("topicId") UUID topicId,
                                              Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId
            and (:topicMode = 'ALL' or (:topicMode = 'GENERAL' and m.topicId is null) or (:topicMode = 'TOPIC' and m.topicId = :topicId))
            and not exists (select 1 from ChatTopicJpaEntity t where t.id = m.topicId and t.deletedAt is not null)
            and (:filter = 'NONE'
                           or (:filter = 'MEDIA' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind in :mediaKinds))
                           or (:filter = 'DOCUMENTS' and exists (select 1 from AttachmentJpaEntity a where a.messageId = m.id and a.kind = :documentKind))
                           or (:filter = 'LINKS' and m.body is not null and (lower(m.body) like '%http://%' or lower(m.body) like '%https://%')))
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findFilteredLatest(@Param("chatId") UUID chatId,
                                              @Param("filter") String filter,
                                              @Param("mediaKinds") List<AttachmentKind> mediaKinds,
                                              @Param("documentKind") AttachmentKind documentKind,
                                             @Param("topicMode") String topicMode,
                                             @Param("topicId") UUID topicId,
                                              Pageable pageable);

    // Два запроса вместо ":cursorAt is null or ...": PostgreSQL не определяет тип
    // null-параметра (SQLState 42P18 -> 500). Курсорные параметры здесь non-null.
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId
              and m.body is not null
              and lower(m.body) like :pattern escape '\\'
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> searchByBody(@Param("chatId") UUID chatId, @Param("pattern") String pattern,
                                        Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId
              and m.body is not null
              and lower(m.body) like :pattern escape '\\'
              and (m.createdAt < :cursorAt or (m.createdAt = :cursorAt and m.id < :cursorId))
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> searchByBodyAfterCursor(@Param("chatId") UUID chatId, @Param("pattern") String pattern,
                                                   @Param("cursorAt") Instant cursorAt, @Param("cursorId") UUID cursorId,
                                                   Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.parentMessageId = :postId
            order by m.createdAt asc, m.id asc
            """)
    List<MessageJpaEntity> findComments(@Param("chatId") UUID chatId, @Param("postId") UUID postId,
                                        Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.parentMessageId = :postId
              and (m.createdAt > :cursorAt or (m.createdAt = :cursorAt and m.id > :cursorId))
            order by m.createdAt asc, m.id asc
            """)
    List<MessageJpaEntity> findCommentsAfterCursor(@Param("chatId") UUID chatId, @Param("postId") UUID postId,
                                                   @Param("cursorAt") Instant cursorAt, @Param("cursorId") UUID cursorId,
                                                   Pageable pageable);

    /** #253: комментарии всех постов канала, новейшие первыми (без удалённых). */
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.parentMessageId is not null and m.deletedAt is null
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findChannelComments(@Param("chatId") UUID chatId, Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.parentMessageId is not null and m.deletedAt is null
              and (m.createdAt < :cursorAt or (m.createdAt = :cursorAt and m.id < :cursorId))
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findChannelCommentsAfterCursor(@Param("chatId") UUID chatId,
                                                          @Param("cursorAt") Instant cursorAt, @Param("cursorId") UUID cursorId,
                                                          Pageable pageable);

    /** #253: кандидаты на последний комментарий по каналам (tie по id добираем в Java). */
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId in :chatIds and m.parentMessageId is not null and m.deletedAt is null
              and m.createdAt = (
                select max(m2.createdAt) from MessageJpaEntity m2
                where m2.chatId = m.chatId and m2.parentMessageId is not null and m2.deletedAt is null
              )
            """)
    List<MessageJpaEntity> findLastCommentCandidatesByChatIds(@Param("chatIds") Collection<UUID> chatIds);

    /** #253: непрочитанные комментарии (chatId, postId, число) — чужие, без отметки (user, post) новее комментария. */
    @Query("""
            select m.chatId, m.parentMessageId, count(m) from MessageJpaEntity m
            where m.chatId in :chatIds and m.parentMessageId is not null
              and m.deletedAt is null and m.senderId <> :readerId
              and not exists (
                select r.id from PostCommentReadJpaEntity r
                where r.postId = m.parentMessageId and r.userId = :readerId and r.readAt >= m.createdAt
              )
            group by m.chatId, m.parentMessageId
            """)
    List<Object[]> countUnreadCommentsByChatIds(@Param("readerId") UUID readerId, @Param("chatIds") Collection<UUID> chatIds);

    /** #262: последнее неудалённое — в превью ленты чатов «Сообщение удалено» не показываем. */
    Optional<MessageJpaEntity> findFirstByChatIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(UUID chatId);

    /**
     * Кандидаты на последнее сообщение по чатам (берём max createdAt; tie по id добираем в Java).
     * #262: только неудалённые — удалив последнее, видим предыдущее; удалены все — превью пустое.
     */
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId in :chatIds and m.deletedAt is null and m.createdAt = (
                select max(m2.createdAt) from MessageJpaEntity m2 where m2.chatId = m.chatId and m2.deletedAt is null
            )
            """)
    List<MessageJpaEntity> findLastCandidatesByChatIds(@Param("chatIds") Collection<UUID> chatIds);

    /** Батч непрочитанных: один запрос на все чаты (lastReadAt берётся из участника). */
    @Query("""
            select m.chatId, count(m) from MessageJpaEntity m, ChatParticipantJpaEntity p
            where p.chatId = m.chatId and p.userId = :userId and m.chatId in :chatIds
              and m.senderId <> :userId and m.deletedAt is null
              and (p.lastReadAt is null or m.createdAt > p.lastReadAt)
            group by m.chatId
            """)
    List<Object[]> countUnreadByChatIds(@Param("userId") UUID userId, @Param("chatIds") Collection<UUID> chatIds);

    /**
     * #629: батч непрочитанных для форумов. Сообщение прочитано, если оно не новее lastReadAt участника
     * или не новее прочтения своей темы (для topic_id null — General). Только подзапросы: без join-ов с ссылкой на m в ON.
     */
    @Query("""
            select m.chatId, count(m) from MessageJpaEntity m, ChatParticipantJpaEntity p
            where p.chatId = m.chatId and p.userId = :userId and m.chatId in :chatIds
              and m.senderId <> :userId and m.deletedAt is null
              and (p.lastReadAt is null or m.createdAt > p.lastReadAt)
              and not exists (
                select 1 from TopicReadJpaEntity r
                where r.userId = :userId and r.lastReadAt >= m.createdAt
                  and (r.topicId = m.topicId
                       or (m.topicId is null and r.topicId in (
                            select g.id from ChatTopicJpaEntity g where g.chatId = m.chatId and g.general = true))))
            group by m.chatId
            """)
    List<Object[]> countUnreadForumByChatIds(@Param("userId") UUID userId, @Param("chatIds") Collection<UUID> chatIds);

    /** Батч числа комментариев к постам. */
    @Query("select m.parentMessageId, count(m) from MessageJpaEntity m where m.parentMessageId in :postIds group by m.parentMessageId")
    List<Object[]> countCommentsByPostIds(@Param("postIds") Collection<UUID> postIds);

    // #83: непрочитанные комментарии к постам без отметки прочтения — непрочитаны все (кроме своих и удалённых).
    // Пустую коллекцию postIds в сервис не передаём (Spring Data на пустом "in :postIds" падает).
    @Query("""
            select m.parentMessageId, count(m) from MessageJpaEntity m
            where m.parentMessageId in :postIds and m.deletedAt is null and m.senderId <> :readerId
            group by m.parentMessageId
            """)
    List<Object[]> countUnreadCommentsAll(@Param("readerId") UUID readerId, @Param("postIds") Collection<UUID> postIds);

    /** #83: непрочитанные комментарии к постам с отметкой — только созданные после read_at (join с post_comment_reads). */
    @Query("""
            select m.parentMessageId, count(m) from MessageJpaEntity m, PostCommentReadJpaEntity r
            where r.postId = m.parentMessageId and r.userId = :readerId and r.postId in :postIds
              and m.deletedAt is null and m.senderId <> :readerId and m.createdAt > r.readAt
            group by m.parentMessageId
            """)
    List<Object[]> countUnreadCommentsAfterRead(@Param("readerId") UUID readerId, @Param("postIds") Collection<UUID> postIds);

    /** #313: истёкшие SECRET — порциями. */
    List<MessageJpaEntity> findByExpiresAtIsNotNullAndExpiresAtLessThanEqualOrderByExpiresAtAsc(Instant now, org.springframework.data.domain.Pageable page);

    List<MessageJpaEntity> findByExpiresAtIsNotNullAndExpiresAtLessThanEqualOrderByExpiresAtAsc(Instant now);

    /** #72: все сообщения чата (включая мягко удалённые) для физического удаления. */
    @Query("select m from MessageJpaEntity m where m.chatId = :chatId order by m.createdAt asc, m.id asc")
    List<MessageJpaEntity> findAllInChat(@Param("chatId") UUID chatId, Pageable pageable);

    /** #7 «Очистить историю»: мягко удалить все живые сообщения чата одним UPDATE. */
    @Modifying
    @Query("update MessageJpaEntity m set m.deletedAt = :now where m.chatId = :chatId and m.deletedAt is null")
    int softDeleteAllInChat(@Param("chatId") UUID chatId, @Param("now") Instant now);
    long countByParentMessageId(UUID parentMessageId);
    long countByChatIdAndSenderIdNotAndDeletedAtIsNullAndCreatedAtAfter(UUID chatId, UUID readerId, Instant after);
    long countByChatIdAndSenderIdNotAndDeletedAtIsNull(UUID chatId, UUID readerId);

    // ---- #424: темы форума ----

    /** Мягко удалить живые сообщения темы; topic_id сохраняется, чтобы они не всплывали в General (тема помечается удалённой). */
    @Modifying
    @Query("update MessageJpaEntity m set m.deletedAt = :now where m.topicId = :topicId and m.deletedAt is null")
    int softDeleteTopicMessages(@Param("topicId") UUID topicId, @Param("now") Instant now);

    /** Последнее живое сообщение темы (по индексу chat_id, topic_id, created_at); limit 1 через Pageable. */
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.topicId = :topicId and m.deletedAt is null and m.parentMessageId is null
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findLastInTopic(@Param("chatId") UUID chatId, @Param("topicId") UUID topicId, Pageable page);

    /** Последнее живое сообщение General (topic_id is null). */
    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.topicId is null and m.deletedAt is null and m.parentMessageId is null
            order by m.createdAt desc, m.id desc
            """)
    List<MessageJpaEntity> findLastInGeneral(@Param("chatId") UUID chatId, Pageable page);

    /** Непрочитанные в темах (кроме General): после max(границы чата, границы темы), чужие, живые. */
    @Query("""
            select m.topicId, count(m) from MessageJpaEntity m
            left join TopicReadJpaEntity r on r.topicId = m.topicId and r.userId = :userId
            where m.chatId = :chatId and m.topicId is not null and m.deletedAt is null and m.senderId <> :userId
            and m.createdAt > :base and (r.lastReadAt is null or m.createdAt > r.lastReadAt)
            group by m.topicId
            """)
    List<Object[]> countUnreadByTopics(@Param("chatId") UUID chatId, @Param("userId") UUID userId, @Param("base") Instant base);

    /** Непрочитанные в General (topic_id null). */
    @Query("""
            select count(m) from MessageJpaEntity m
            where m.chatId = :chatId and m.topicId is null and m.deletedAt is null and m.senderId <> :userId
            and m.createdAt > :after
            """)
    long countUnreadInGeneral(@Param("chatId") UUID chatId, @Param("userId") UUID userId, @Param("after") Instant after);
}
