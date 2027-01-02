package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #752: ограничение участника группы/канала; untilDate == null — навсегда. Полный набор прав — не ограничение. */
public record ChatRestriction(UUID chatId, UUID userId, boolean canSendMessages, boolean canSendMedia,
                              boolean canSendPolls, boolean canSendOther, UUID restrictedBy,
                              Instant untilDate, Instant createdAt) {
    /** Что именно проверяется при действии пользователя. */
    public enum Kind { MESSAGE, MEDIA, POLLS, OTHER }

    public boolean isActive(Instant now) {
        return untilDate == null || untilDate.isAfter(now);
    }

    /** Все права разрешены — запись не нужна (снятие ограничений). */
    public boolean isFull() {
        return canSendMessages && canSendMedia && canSendPolls && canSendOther;
    }

    public boolean allows(Kind kind) {
        return switch (kind) {
            case MESSAGE -> canSendMessages;
            case MEDIA -> canSendMedia;
            case POLLS -> canSendPolls;
            case OTHER -> canSendOther;
        };
    }
}
