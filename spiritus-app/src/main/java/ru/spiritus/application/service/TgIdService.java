package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.User;

/**
 * #690: числовые id для клиентов/Bot API. Значения хранятся в {@code users.tg_num}/{@code chats.tg_num}
 * (последовательности); здесь только отображение в «внешний» id: пользователь и личный чат — как есть,
 * GROUP/CHANNEL — отрицательное число со смещением, как в Telegram (-100…).
 */
@Service
public class TgIdService {
    /** Смещение для групп и каналов: {@code -(1_000_000_000_000 + num)}. */
    public static final long GROUP_OFFSET = 1_000_000_000_000L;

    public long userNum(User user) {
        return requireNum(user.getTgNum(), "user");
    }

    public long chatNum(Chat chat) {
        long num = requireNum(chat.getTgNum(), "chat");
        return chat.getType() == ChatType.GROUP || chat.getType() == ChatType.CHANNEL ? -(GROUP_OFFSET + num) : num;
    }

    private static long requireNum(Long num, String what) {
        if (num == null) throw new IllegalStateException(what + " has no numeric id yet (not persisted)");
        return num;
    }
}
