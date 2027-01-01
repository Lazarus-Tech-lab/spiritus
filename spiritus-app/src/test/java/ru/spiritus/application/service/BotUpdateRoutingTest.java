package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;
import ru.spiritus.domain.ParticipantRole;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #698: privacy mode группы и статусы участника — таблица случаев. */
class BotUpdateRoutingTest {
    private static boolean privacy(String text, boolean replyToBot) {
        return BotUpdateRouting.deliverGroupMessage(true, false, text, "MyBot", replyToBot);
    }

    @Test
    void privacyOnDeliversOnlyAddressedMessages() {
        assertTrue(privacy("/start", false));
        assertTrue(privacy("/start arg", false));
        assertTrue(privacy("/start@mybot", false));
        assertTrue(privacy("/start@MyBot hi", false));
        assertFalse(privacy("/start@otherbot", false));
        assertTrue(privacy("hey @mybot look", false));
        assertTrue(privacy("@MyBot", false));
        assertFalse(privacy("hey @mybot2 look", false));
        assertFalse(privacy("hey @other", false));
        assertFalse(privacy("just talking", false));
        assertFalse(privacy(null, false));
        assertFalse(privacy("   ", false));
        assertTrue(privacy("any text", true));
        assertFalse(privacy("/", false));
    }

    @Test
    void privacyOffOrAdminDeliversEverything() {
        assertTrue(BotUpdateRouting.deliverGroupMessage(false, false, "chatter", "MyBot", false));
        assertTrue(BotUpdateRouting.deliverGroupMessage(true, true, "chatter", "MyBot", false));
        assertTrue(BotUpdateRouting.deliverGroupMessage(true, true, null, "MyBot", false));
    }

    @Test
    void statusMapping() {
        assertEquals("creator", BotUpdateRouting.status(ParticipantRole.OWNER));
        assertEquals("administrator", BotUpdateRouting.status(ParticipantRole.ADMIN));
        assertEquals("administrator", BotUpdateRouting.status(ParticipantRole.POSTER));
        assertEquals("member", BotUpdateRouting.status(ParticipantRole.MEMBER));
        assertEquals("member", BotUpdateRouting.status(ParticipantRole.SUBSCRIBER));
        assertEquals("left", BotUpdateRouting.status(null));
    }
}
