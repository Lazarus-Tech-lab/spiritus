package ru.spiritus.application.port.out;

import ru.spiritus.domain.UserSession;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: UserSessionRepository (arch_repo_session) — сессии устройств. */
public interface UserSessionRepository {
    UserSession save(UserSession session);
    Optional<UserSession> findById(UUID id);
    Optional<UserSession> findByRefreshTokenHash(String refreshTokenHash);
    /** Активные = revokedAt is null и expiresAt > now. */
    List<UserSession> findActiveByUserId(UUID userId, Instant now);
    void revokeAllActive(UUID userId, Instant now);
    /** #704: отозвать все активные сеансы, кроме keepId (null — отозвать все). */
    void revokeAllActiveExcept(UUID userId, UUID keepId, Instant now);
}
