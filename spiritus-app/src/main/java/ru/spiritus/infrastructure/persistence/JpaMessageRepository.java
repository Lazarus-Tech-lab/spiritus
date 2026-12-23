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

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.createdAt > :after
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
                                             Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId and m.createdAt < :before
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
                                              Pageable pageable);

    @Query("""
            select m from MessageJpaEntity m
            where m.chatId = :chatId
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
}
