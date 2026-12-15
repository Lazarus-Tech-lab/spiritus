package ru.spiritus.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DomainInvariantsTest {

    @Test
    void messageBodyBlankNormalizesToNullAndTrimmed() {
        assertNull(Message.create(UUID.randomUUID(), UUID.randomUUID(), "   ").getBody());
        Message m = Message.create(UUID.randomUUID(), UUID.randomUUID(), "  hi  ");
        assertEquals("hi", m.getBody());
    }

    @Test
    void directChatHasNoTitleGroupRequiresTitle() {
        UUID user = UUID.randomUUID();
        assertNull(Chat.createDirect(user).getTitle());
        assertThrows(IllegalArgumentException.class, () -> Chat.createGroup(" ", user));
        assertEquals("team", Chat.createGroup("team", user).getTitle());
    }

    @Test
    void attachmentStartsUnattachedAndCanBeAttached() {
        Attachment a = Attachment.createUnattached(UUID.randomUUID(), AttachmentKind.DOCUMENT, "f.txt", "text/plain", 3, null, "key");
        assertFalse(a.isAttached());
        UUID messageId = UUID.randomUUID();
        a.attachTo(messageId);
        assertEquals(messageId, a.getMessageId());
    }

    @Test
    void lastReadAtMovesOnlyForward() {
        ChatParticipant p = ChatParticipant.create(UUID.randomUUID(), UUID.randomUUID(), ParticipantRole.MEMBER);
        Instant t2 = Instant.parse("2026-01-01T00:00:02Z");
        Instant t1 = Instant.parse("2026-01-01T00:00:01Z");
        p.markRead(t2);
        p.markRead(t1);
        assertEquals(t2, p.getLastReadAt());
    }

    @Test
    void userRenameUpdatesDisplayName() {
        User u = User.create("alice", "Alice", "hash");
        u.rename("Alicia");
        assertEquals("Alicia", u.getDisplayName());
        assertThrows(IllegalArgumentException.class, () -> User.create(" ", "Alice", "hash"));
    }
}
