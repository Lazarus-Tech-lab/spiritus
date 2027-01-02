package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ChatRestrictionRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatRestriction;
import ru.spiritus.domain.ChatRestriction.Kind;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #752: правила ChatRestrictionPolicy без БД — права по видам, срок, пропуск DIRECT/SECRET без запроса. */
class ChatRestrictionPolicyTest {
    static class FakeRepo implements ChatRestrictionRepository {
        final Map<String, ChatRestriction> data = new HashMap<>();
        int finds;
        private static String key(UUID c, UUID u) { return c + ":" + u; }
        @Override public ChatRestriction save(ChatRestriction r) { data.put(key(r.chatId(), r.userId()), r); return r; }
        @Override public Optional<ChatRestriction> find(UUID c, UUID u) { finds++; return Optional.ofNullable(data.get(key(c, u))); }
        @Override public void delete(UUID c, UUID u) { data.remove(key(c, u)); }
        @Override public List<ChatRestriction> findByChatIds(Collection<UUID> ids) { return List.of(); }
    }

    final FakeRepo repo = new FakeRepo();
    final ChatRestrictionPolicy policy = new ChatRestrictionPolicy(repo, null);
    final UUID owner = UUID.randomUUID();
    final UUID user = UUID.randomUUID();
    final Instant now = Instant.parse("2027-01-02T10:00:00Z");

    private void restrict(Chat chat, boolean msg, boolean media, boolean polls, boolean other, Instant until) {
        repo.save(new ChatRestriction(chat.getId(), user, msg, media, polls, other, owner, until, now));
    }

    @Test
    void noRecordAllowsEverything() {
        Chat chat = Chat.createGroup("g", owner);
        for (Kind k : Kind.values()) assertDoesNotThrow(() -> policy.require(chat, user, k, now));
    }

    @Test
    void eachKindBlocksOnlyItself() {
        Chat chat = Chat.createGroup("g", owner);
        restrict(chat, true, false, true, true, null);
        assertDoesNotThrow(() -> policy.require(chat, user, Kind.MESSAGE, now));
        assertDoesNotThrow(() -> policy.require(chat, user, Kind.POLLS, now));
        assertDoesNotThrow(() -> policy.require(chat, user, Kind.OTHER, now));
        ApiException e = assertThrows(ApiException.class, () -> policy.require(chat, user, Kind.MEDIA, now));
        assertTrue(e.getMessage().startsWith("restricted:"), e.getMessage());

        restrict(chat, false, true, false, false, null);
        for (Kind k : new Kind[]{Kind.MESSAGE, Kind.POLLS, Kind.OTHER}) {
            assertThrows(ApiException.class, () -> policy.require(chat, user, k, now));
        }
        assertDoesNotThrow(() -> policy.require(chat, user, Kind.MEDIA, now));
    }

    @Test
    void channelIsChecked() {
        Chat channel = Chat.createChannel("c", owner, true);
        restrict(channel, false, true, true, true, null);
        assertThrows(ApiException.class, () -> policy.require(channel, user, Kind.MESSAGE, now));
    }

    @Test
    void expiredRestrictionIsIgnoredAndDeleted() {
        Chat chat = Chat.createGroup("g", owner);
        restrict(chat, false, false, false, false, now.minusSeconds(1));
        assertDoesNotThrow(() -> policy.require(chat, user, Kind.MESSAGE, now));
        assertTrue(repo.data.isEmpty(), "истёкшее ограничение снимается лениво");
        // ещё действует
        restrict(chat, false, false, false, false, now.plusSeconds(60));
        assertThrows(ApiException.class, () -> policy.require(chat, user, Kind.MESSAGE, now));
    }

    @Test
    void directAndSecretSkipWithoutQuery() {
        Chat direct = Chat.createDirect(owner);
        Chat secret = Chat.createSecret(owner);
        policy.require(direct, user, Kind.MESSAGE, now);
        policy.require(secret, user, Kind.MEDIA, now);
        assertEquals(0, repo.finds, "в DIRECT/SECRET запроса в БД быть не должно");
    }

    @Test
    void restrictionModel() {
        var full = new ChatRestriction(UUID.randomUUID(), user, true, true, true, true, owner, null, now);
        assertTrue(full.isFull());
        assertTrue(new ChatRestriction(UUID.randomUUID(), user, true, true, true, false, owner, null, now).allows(Kind.MEDIA));
    }
}
