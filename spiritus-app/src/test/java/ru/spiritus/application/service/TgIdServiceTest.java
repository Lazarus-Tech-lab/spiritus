package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.User;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TgIdServiceTest {
    private final TgIdService ids = new TgIdService();

    private static Chat chat(ChatType type, Long num) {
        return new Chat(UUID.randomUUID(), type, type == ChatType.GROUP || type == ChatType.CHANNEL ? "t" : null,
                false, UUID.randomUUID(), Instant.now(), Instant.now()).withTgNum(num);
    }

    @Test
    void userAndDirectChatKeepPositiveNumber() {
        assertEquals(42L, ids.userNum(User.create("alice", "Alice", "h").withTgNum(42L)));
        assertEquals(7L, ids.chatNum(chat(ChatType.DIRECT, 7L)));
    }

    @Test
    void groupAndChannelAreNegativeWithOffset() {
        assertEquals(-1_000_000_000_005L, ids.chatNum(chat(ChatType.GROUP, 5L)));
        assertEquals(-1_000_000_000_001L, ids.chatNum(chat(ChatType.CHANNEL, 1L)));
    }

    @Test
    void notPersistedHasNoNumber() {
        assertThrows(IllegalStateException.class, () -> ids.userNum(User.create("alice", "Alice", "h")));
        assertThrows(IllegalStateException.class, () -> ids.chatNum(chat(ChatType.GROUP, null)));
    }
}
