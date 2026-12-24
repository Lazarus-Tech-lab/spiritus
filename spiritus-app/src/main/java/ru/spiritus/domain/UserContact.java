package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #504: контакт пользователя (адресная книга, как в Telegram). Не зависит от ContactOverride (имя «для себя»). */
public record UserContact(UUID ownerId, UUID contactId, Instant createdAt) {}
