package ru.spiritus.application.service;

import ru.spiritus.domain.ParticipantRole;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * #698: чистые правила доставки обновлений боту — privacy mode в группе и статусы участника (Bot API ChatMember).
 * Без Spring и БД, чтобы тестировать таблицей случаев.
 */
public final class BotUpdateRouting {
    private BotUpdateRouting() {}

    public static final String CREATOR = "creator";
    public static final String ADMINISTRATOR = "administrator";
    public static final String MEMBER = "member";
    public static final String LEFT = "left";
    public static final String KICKED = "kicked";
    /** #752: участник с ограничениями (restrictChatMember). */
    public static final String RESTRICTED = "restricted";

    /** Роль участника -> статус Bot API; null (не участник) -> left. */
    public static String status(ParticipantRole role) {
        if (role == null) return LEFT;
        return switch (role) {
            case OWNER -> CREATOR;
            case ADMIN, POSTER -> ADMINISTRATOR;
            case MEMBER, SUBSCRIBER -> MEMBER;
        };
    }

    public static boolean isAdminRole(ParticipantRole role) {
        return role == ParticipantRole.OWNER || role == ParticipantRole.ADMIN || role == ParticipantRole.POSTER;
    }

    /**
     * Нужно ли доставить сообщение группы боту. Privacy OFF или бот — админ группы: всё. Иначе: команда
     * {@code /cmd} или {@code /cmd@этотбот} (чужой {@code @other} — нет), упоминание {@code @бот}, ответ на
     * сообщение самого бота.
     */
    public static boolean deliverGroupMessage(boolean privacyMode, boolean botIsAdmin, String text,
                                              String botUsername, boolean replyToThisBot) {
        if (!privacyMode || botIsAdmin) return true;
        if (replyToThisBot) return true;
        if (text == null || text.isBlank()) return false;
        String name = botUsername == null ? "" : botUsername.toLowerCase(Locale.ROOT);
        if (text.startsWith("/") && text.length() > 1) {
            int end = 1;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end))) end++;
            String cmd = text.substring(1, end);
            int at = cmd.indexOf('@');
            if (at < 0) return true;
            if (!name.isEmpty() && cmd.substring(at + 1).equalsIgnoreCase(name)) return true;
        }
        return !name.isEmpty() && mentions(text, name);
    }

    /** Есть ли в тексте {@code @username} как отдельное слово (без учёта регистра). */
    public static boolean mentions(String text, String username) {
        if (text == null || username == null || username.isEmpty()) return false;
        return Pattern.compile("(?<![A-Za-z0-9_])@" + Pattern.quote(username) + "(?![A-Za-z0-9_])",
                Pattern.CASE_INSENSITIVE).matcher(text).find();
    }
}
