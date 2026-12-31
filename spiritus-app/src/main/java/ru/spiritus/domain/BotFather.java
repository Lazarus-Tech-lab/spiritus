package ru.spiritus.domain;

import java.util.UUID;

/** #694: системный бот @botfather (kind=SYSTEM). Фиксированный id — создаётся миграцией и инициализатором. */
public final class BotFather {
    private BotFather() {}

    public static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    public static final String USERNAME = "botfather";
    public static final String DISPLAY_NAME = "BotFather";
    public static final String PASSWORD_HASH = "!";
    public static final int MAX_BOTS_PER_OWNER = 20;

    public static boolean isReservedUsername(String username) {
        return username != null && USERNAME.equalsIgnoreCase(username.trim());
    }
}
