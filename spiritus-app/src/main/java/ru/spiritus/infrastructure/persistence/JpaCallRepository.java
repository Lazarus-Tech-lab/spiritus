package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.CallJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #465: звонки. Все переходы — условные UPDATE, результат = число изменённых строк (1 — выиграл). */
public interface JpaCallRepository extends JpaRepository<CallJpaEntity, UUID> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CallJpaEntity c set c.status = 'ACTIVE', c.calleeSessionId = :sid, c.answeredAt = :now "
            + "where c.id = :id and c.status = 'RINGING'")
    int accept(@Param("id") UUID id, @Param("sid") UUID calleeSessionId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CallJpaEntity c set c.status = 'ENDED', c.endReason = :reason, c.endedAt = :now "
            + "where c.id = :id and c.status = :from")
    int end(@Param("id") UUID id, @Param("from") String from, @Param("reason") String reason, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CallJpaEntity c set c.videoUsed = true where c.id = :id")
    int markVideoUsed(@Param("id") UUID id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CallJpaEntity c set c.messageId = :mid where c.id = :id")
    int attachMessage(@Param("id") UUID id, @Param("mid") UUID messageId);

    @Query("select c from CallJpaEntity c where (c.callerId = :uid or c.calleeId = :uid) and c.status in ('RINGING', 'ACTIVE') "
            + "order by c.createdAt desc")
    List<CallJpaEntity> findActiveFor(@Param("uid") UUID userId, Pageable pageable);

    @Query("select c from CallJpaEntity c where (c.callerId = :uid or c.calleeId = :uid) "
            + "order by c.createdAt desc, c.id desc")
    List<CallJpaEntity> history(@Param("uid") UUID userId, Pageable pageable);

    @Query("select c from CallJpaEntity c where (c.callerId = :uid or c.calleeId = :uid) "
            + "and (c.createdAt < :cursorAt or (c.createdAt = :cursorAt and c.id < :cursorId)) "
            + "order by c.createdAt desc, c.id desc")
    List<CallJpaEntity> historyAfter(@Param("uid") UUID userId, @Param("cursorAt") Instant cursorAt,
                                     @Param("cursorId") UUID cursorId, Pageable pageable);

    @Query("select c from CallJpaEntity c where c.status = 'RINGING' and c.createdAt < :threshold order by c.createdAt")
    List<CallJpaEntity> ringingBefore(@Param("threshold") Instant threshold);

    @Query("select c from CallJpaEntity c where c.status = 'ACTIVE' and c.answeredAt < :threshold order by c.createdAt")
    List<CallJpaEntity> activeAnsweredBefore(@Param("threshold") Instant threshold);

    @Query("select c from CallJpaEntity c where c.messageId in :ids")
    List<CallJpaEntity> findByMessageIds(@Param("ids") Collection<UUID> ids);

    boolean existsByMessageId(UUID messageId);
}
