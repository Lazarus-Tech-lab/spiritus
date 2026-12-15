package ru.spiritus.infrastructure.security;

import ru.spiritus.domain.SystemRole;

import java.util.UUID;

/** Principal текущего пользователя (access JWT: sub, sid=sessionId, role). */
public record AuthenticatedUser(UUID userId, String username, UUID sessionId, SystemRole role) {}
