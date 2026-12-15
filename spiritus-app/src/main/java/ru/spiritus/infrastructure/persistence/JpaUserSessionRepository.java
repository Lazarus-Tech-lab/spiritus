package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.UserSessionJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaUserSessionRepository extends JpaRepository<UserSessionJpaEntity, UUID> {
    Optional<UserSessionJpaEntity> findByRefreshTokenHash(String refreshTokenHash);
    List<UserSessionJpaEntity> findByUserIdAndRevokedAtIsNullAndExpiresAtAfterOrderByLastActivityAtDesc(UUID userId, Instant now);
}
