package ru.spiritus.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** #30: инварианты ссылки-приглашения. */
class InviteLinkTest {
    private final Instant now = Instant.now();

    @Test
    void newLinkIsActiveWithUniqueUrlSafeToken() {
        InviteLink a = InviteLink.create(UUID.randomUUID(), UUID.randomUUID(), null, null, now);
        InviteLink b = InviteLink.create(UUID.randomUUID(), UUID.randomUUID(), null, null, now);
        assertTrue(a.isActive(now));
        assertNotEquals(a.getToken(), b.getToken());
        assertEquals(22, a.getToken().length());
        assertTrue(a.getToken().matches("[A-Za-z0-9_-]+"));
    }

    @Test
    void rejectsBadLimitAndPastExpiry() {
        UUID c = UUID.randomUUID();
        assertThrows(IllegalArgumentException.class, () -> InviteLink.create(c, c, null, 0, now));
        assertThrows(IllegalArgumentException.class, () -> InviteLink.create(c, c, now.minusSeconds(1), null, now));
    }

    @Test
    void expiredRevokedExhaustedAreInactive() {
        UUID c = UUID.randomUUID();
        Instant created = now.minus(2, ChronoUnit.HOURS);
        assertFalse(new InviteLink(UUID.randomUUID(), c, "t", c, now.minusSeconds(1), null, 0, null, created).isActive(now));
        assertFalse(new InviteLink(UUID.randomUUID(), c, "t", c, null, null, 0, now, created).isActive(now));
        assertFalse(new InviteLink(UUID.randomUUID(), c, "t", c, null, 3, 3, null, created).isActive(now));
        assertTrue(new InviteLink(UUID.randomUUID(), c, "t", c, now.plusSeconds(60), 3, 2, null, created).isActive(now));
    }
}
