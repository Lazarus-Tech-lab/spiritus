package ru.spiritus.application.event;

import java.util.UUID;

/** #691: пользователь написал в личный чат с @spiritus (после коммита сообщения). */
public record UserWroteToSystem(UUID userId, UUID chatId) {}
