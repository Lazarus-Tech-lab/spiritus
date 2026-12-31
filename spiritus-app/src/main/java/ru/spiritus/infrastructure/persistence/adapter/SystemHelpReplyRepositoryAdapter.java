package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.SystemHelpReplyRepository;
import ru.spiritus.infrastructure.persistence.JpaSystemHelpReplyRepository;
import ru.spiritus.infrastructure.persistence.entity.SystemHelpReplyJpaEntity;

import java.time.Instant;
import java.util.UUID;

@Repository
public class SystemHelpReplyRepositoryAdapter implements SystemHelpReplyRepository {
    private final JpaSystemHelpReplyRepository jpa;

    public SystemHelpReplyRepositoryAdapter(JpaSystemHelpReplyRepository jpa) { this.jpa = jpa; }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryAcquire(UUID userId, Instant now, Instant threshold) {
        if (jpa.touchIfStale(userId, now, threshold) > 0) return true;
        if (jpa.existsById(userId)) return false;
        try {
            jpa.saveAndFlush(new SystemHelpReplyJpaEntity(userId, now));
            return true;
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            return false;
        }
    }
}
