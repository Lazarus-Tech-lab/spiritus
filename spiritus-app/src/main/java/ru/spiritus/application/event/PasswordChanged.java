package ru.spiritus.application.event;

import java.util.UUID;

/** #704: пользователь сменил пароль. */
public record PasswordChanged(UUID userId) {}
