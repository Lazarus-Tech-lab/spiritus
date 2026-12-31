package ru.spiritus.application.event;

import java.util.UUID;

/** #691: пользователь написал в личный чат с системным аккаунтом (после коммита сообщения); #694: + кто и какое сообщение. */
public record UserWroteToSystem(UUID userId, UUID chatId, UUID systemUserId, UUID messageId) {}
