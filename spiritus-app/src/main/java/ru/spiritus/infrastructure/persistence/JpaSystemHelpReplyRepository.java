package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.SystemHelpReplyJpaEntity;

import java.time.Instant;
import java.util.UUID;

public interface JpaSystemHelpReplyRepository extends JpaRepository<SystemHelpReplyJpaEntity, UUID> {
    @Modifying
    @Query("update SystemHelpReplyJpaEntity e set e.lastSentAt = :now where e.userId = :userId and e.lastSentAt < :threshold")
    int touchIfStale(@Param("userId") UUID userId, @Param("now") Instant now, @Param("threshold") Instant threshold);
}
