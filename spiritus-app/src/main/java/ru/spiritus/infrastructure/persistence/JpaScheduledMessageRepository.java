package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ScheduledMessageJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #26 (B13): отложенные сообщения. */
public interface JpaScheduledMessageRepository extends JpaRepository<ScheduledMessageJpaEntity, UUID> {
    List<ScheduledMessageJpaEntity> findByAuthorIdAndChatIdAndStatusOrderBySendAtAsc(UUID authorId, UUID chatId, String status);

    @Query("select m.id from ScheduledMessageJpaEntity m where (m.status = 'PENDING' and m.sendAt <= :now) "
            + "or (m.status = 'SENDING' and m.updatedAt <= :staleBefore) order by m.sendAt asc")
    List<UUID> findDueIds(@Param("now") Instant now, @Param("staleBefore") Instant staleBefore, Pageable page);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ScheduledMessageJpaEntity m set m.status = 'SENDING', m.updatedAt = :now where m.id = :id "
            + "and ((m.status = 'PENDING' and m.sendAt <= :now) or (m.status = 'SENDING' and m.updatedAt <= :staleBefore))")
    int claim(@Param("id") UUID id, @Param("now") Instant now, @Param("staleBefore") Instant staleBefore);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ScheduledMessageJpaEntity m set m.body = coalesce(:body, m.body), m.sendAt = coalesce(:sendAt, m.sendAt), "
            + "m.updatedAt = :now where m.id = :id and m.status = 'PENDING'")
    int editIfPending(@Param("id") UUID id, @Param("body") String body, @Param("sendAt") Instant sendAt, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ScheduledMessageJpaEntity m set m.status = 'CANCELLED', m.updatedAt = :now where m.id = :id and m.status = 'PENDING'")
    int cancelIfPending(@Param("id") UUID id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ScheduledMessageJpaEntity m set m.status = 'SENT', m.messageId = :messageId, m.error = null, "
            + "m.updatedAt = :now where m.id = :id")
    int markSent(@Param("id") UUID id, @Param("messageId") UUID messageId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update ScheduledMessageJpaEntity m set m.status = 'FAILED', m.error = :error, m.updatedAt = :now where m.id = :id")
    int markFailed(@Param("id") UUID id, @Param("error") String error, @Param("now") Instant now);
}
