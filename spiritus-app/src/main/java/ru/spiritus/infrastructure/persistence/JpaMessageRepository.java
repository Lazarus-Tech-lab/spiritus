package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.infrastructure.persistence.entity.MessageJpaEntity;

import java.time.Instant;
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

    Optional<MessageJpaEntity> findFirstByChatIdOrderByCreatedAtDescIdDesc(UUID chatId);
    List<MessageJpaEntity> findByExpiresAtIsNotNullAndExpiresAtLessThanEqualOrderByExpiresAtAsc(Instant now);
    long countByParentMessageId(UUID parentMessageId);
    long countByChatIdAndSenderIdNotAndDeletedAtIsNullAndCreatedAtAfter(UUID chatId, UUID readerId, Instant after);
    long countByChatIdAndSenderIdNotAndDeletedAtIsNull(UUID chatId, UUID readerId);
}
