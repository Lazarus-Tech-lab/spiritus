package ru.spiritus.notification.security;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, String username) {}
