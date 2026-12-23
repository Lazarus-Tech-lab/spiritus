package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * #332: исключение настройки приватности: [mode] ALLOW (показать, когда «никто») или DENY (скрыть, когда «все»)
 * для пользователя [targetUserId] или всех участников чата [targetChatId]. [setting] — AVATAR (на будущее — другие).
 */
public record PrivacyException(UUID id, UUID ownerId, String setting, String mode, UUID targetUserId, UUID targetChatId, Instant createdAt) {
    public static final String AVATAR = "AVATAR";
    public static final String ALLOW = "ALLOW";
    public static final String DENY = "DENY";
}
