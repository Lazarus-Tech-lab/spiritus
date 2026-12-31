package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** #694: формат токена, уникальность, хеш и префикс. */
class BotTokenServiceTest {
    private final BotTokenService service = new BotTokenService(null);

    @Test
    void formatAndUniqueness() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            String t = service.generate(12345L);
            assertTrue(t.matches("^12345:[A-Za-z0-9_-]{35}$"), t);
            assertTrue(seen.add(t));
        }
    }

    @Test
    void hashIsSha256HexAndPrefixIsShort() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", BotTokenService.hash("abc"));
        String t = service.generate(7L);
        assertEquals(t.substring(0, "7:".length() + 4), BotTokenService.prefixOf(t));
        assertEquals(64, BotTokenService.hash(t).length());
    }
}
