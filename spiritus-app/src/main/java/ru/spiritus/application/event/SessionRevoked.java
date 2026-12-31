package ru.spiritus.application.event;

import java.util.UUID;

/** #691: сессию отозвали не через контроллер сессий (кнопка у @spiritus) — сбросить кэш статуса сессии. */
public record SessionRevoked(UUID sessionId) {}
