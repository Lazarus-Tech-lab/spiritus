package ru.spiritus.notification.security;

import java.util.UUID;

/** sessionId — claim sid access JWT (#252: по нему закрываются потоки отозванной сессии). */
public record AuthenticatedUser(UUID userId, String username, UUID sessionId) {
    public AuthenticatedUser(UUID userId, String username) { this(userId, username, null); }
}
