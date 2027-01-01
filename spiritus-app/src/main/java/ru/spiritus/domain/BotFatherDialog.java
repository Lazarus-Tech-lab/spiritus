package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #694: состояние диалога пользователя с @botfather (нет записи — диалог свободный). */
public class BotFatherDialog {
    public static final String NEWBOT_NAME = "NEWBOT_NAME";
    public static final String NEWBOT_USERNAME = "NEWBOT_USERNAME";
    public static final String SET_DESCRIPTION = "SET_DESCRIPTION";
    public static final String SET_ABOUT = "SET_ABOUT";
    public static final String SET_COMMANDS = "SET_COMMANDS";
    public static final String SET_USERPIC = "SET_USERPIC";
    /** #736: /setinline — ждём подсказку inline-режима («-» — выключить). */
    public static final String SET_INLINE = "SET_INLINE";

    private final UUID userId;
    private final String state;
    private final UUID botUserId;
    private final String data;
    private final Instant updatedAt;

    public BotFatherDialog(UUID userId, String state, UUID botUserId, String data, Instant updatedAt) {
        this.userId = userId; this.state = state; this.botUserId = botUserId; this.data = data; this.updatedAt = updatedAt;
    }

    public UUID getUserId() { return userId; }
    public String getState() { return state; }
    public UUID getBotUserId() { return botUserId; }
    /** Для NEWBOT_USERNAME — введённое имя бота. */
    public String getData() { return data; }
    public Instant getUpdatedAt() { return updatedAt; }
}
