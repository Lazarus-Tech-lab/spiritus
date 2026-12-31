package ru.spiritus.application.event;

import java.util.UUID;

/** #691: пользователь завершил все сеансы (logout-all). */
public record AllSessionsRevoked(UUID userId) {}
