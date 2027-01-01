package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.UserSessionRepository;
import ru.spiritus.domain.UserSession;
import ru.spiritus.infrastructure.persistence.JpaUserSessionRepository;
import ru.spiritus.infrastructure.persistence.entity.UserSessionJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class UserSessionRepositoryAdapter implements UserSessionRepository {
    private final JpaUserSessionRepository jpa;

    public UserSessionRepositoryAdapter(JpaUserSessionRepository jpa) { this.jpa = jpa; }

    @Override public UserSession save(UserSession session) {
        return toDomain(jpa.save(toEntity(session)));
    }
    @Override public Optional<UserSession> findById(UUID id) {
        return jpa.findById(id).map(UserSessionRepositoryAdapter::toDomain);
    }
    @Override public Optional<UserSession> findByRefreshTokenHash(String refreshTokenHash) {
        return jpa.findByRefreshTokenHash(refreshTokenHash).map(UserSessionRepositoryAdapter::toDomain);
    }
    @Override public List<UserSession> findActiveByUserId(UUID userId, Instant now) {
        return jpa.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastActivityAtDesc(userId, now)
                .stream().map(UserSessionRepositoryAdapter::toDomain).toList();
    }
    @Override @Transactional
    public void revokeAllActive(UUID userId, Instant now) {
        jpa.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastActivityAtDesc(userId, Instant.EPOCH)
                .forEach(e -> e.setRevokedAt(now));
        jpa.flush();
    }

    @Override @Transactional
    public void revokeAllActiveExcept(UUID userId, UUID keepId, Instant now) {
        jpa.findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastActivityAtDesc(userId, Instant.EPOCH).stream()
                .filter(e -> keepId == null || !keepId.equals(e.getId()))
                .forEach(e -> e.setRevokedAt(now));
        jpa.flush();
    }

    static UserSessionJpaEntity toEntity(UserSession s) {
        return new UserSessionJpaEntity(s.getId(), s.getUserId(), s.getDeviceName(), s.getUserAgent(), s.getIpAddress(),
                s.getRefreshTokenHash(), s.getLastActivityAt(), s.getExpiresAt(), s.getRevokedAt(), s.getCreatedAt());
    }
    static UserSession toDomain(UserSessionJpaEntity e) {
        return new UserSession(e.getId(), e.getUserId(), e.getDeviceName(), e.getUserAgent(), e.getIpAddress(),
                e.getRefreshTokenHash(), e.getLastActivityAt(), e.getExpiresAt(), e.getRevokedAt(), e.getCreatedAt());
    }
}
