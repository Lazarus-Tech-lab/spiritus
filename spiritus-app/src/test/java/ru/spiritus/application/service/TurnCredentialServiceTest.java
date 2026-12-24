package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TurnCredentialServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochSecond(1_000_000), ZoneOffset.UTC);

    @Test
    void форматИСрокУчётки() throws Exception {
        UUID user = UUID.randomUUID();
        var svc = new TurnCredentialService("s3cret", "203.0.113.5", 3600, CLOCK);
        var resp = svc.iceServers(user);

        assertEquals(3600, resp.ttlSeconds());
        assertEquals(2, resp.iceServers().size());
        var stun = resp.iceServers().get(0);
        assertEquals("stun:203.0.113.5:3478", stun.urls().get(0));
        assertNull(stun.username());

        var turn = resp.iceServers().get(1);
        assertTrue(turn.urls().contains("turn:203.0.113.5:3478?transport=udp"));
        assertTrue(turn.urls().contains("turns:203.0.113.5:5349?transport=tcp"));
        assertEquals((1_000_000 + 3600) + ":" + user, turn.username());

        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec("s3cret".getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        String expected = Base64.getEncoder().encodeToString(mac.doFinal(turn.username().getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, turn.credential());
    }

    @Test
    void безНастройкиСписокПуст() {
        assertTrue(new TurnCredentialService("", "203.0.113.5", 3600, CLOCK).iceServers(UUID.randomUUID()).iceServers().isEmpty());
        assertTrue(new TurnCredentialService("x", "", 3600, CLOCK).iceServers(UUID.randomUUID()).iceServers().isEmpty());
    }
}
