package ru.spiritus.application.event;

import java.time.Instant;
import java.util.UUID;

/** #691: выдана новая сессия при входе (login). Слушатель AFTER_COMMIT шлёт уведомление от @spiritus. */
public record NewSessionCreated(UUID userId, UUID sessionId, String deviceName, String userAgent,
                                String ipAddress, Instant at) {}
