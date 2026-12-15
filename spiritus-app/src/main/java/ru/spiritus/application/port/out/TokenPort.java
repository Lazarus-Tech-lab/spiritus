package ru.spiritus.application.port.out;

import ru.spiritus.domain.SystemRole;

import java.util.UUID;

/** Порт токенов (arch_auth): выпуск/проверка access JWT (claims: sub, sid=sessionId, role). */
public interface TokenPort {
    record ParsedToken(UUID userId, String username, UUID sessionId, SystemRole role) {}

    String createAccessToken(UUID userId, String username, UUID sessionId, SystemRole role);
    ParsedToken parseAccessToken(String token);
    long accessTokenTtlSeconds();
}
