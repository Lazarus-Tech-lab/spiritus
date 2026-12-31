package ru.spiritus.domain;

import java.util.UUID;

/** #691: служебный аккаунт @spiritus (kind=SYSTEM). Фиксированный id — создаётся миграцией и инициализатором. */
public final class SystemAccount {
    private SystemAccount() {}

    public static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    public static final String USERNAME = "spiritus";
    public static final String DISPLAY_NAME = "Spiritus";
    /** Хеш, который не совпадёт ни с одним паролем: войти под системным аккаунтом нельзя. */
    public static final String PASSWORD_HASH = "!";
    public static final String AVATAR_KEY = "avatars/system-spiritus.png";

    public static boolean isReservedUsername(String username) {
        return username != null && USERNAME.equalsIgnoreCase(username.trim());
    }
}
