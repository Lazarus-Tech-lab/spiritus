package ru.spiritus.notification.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import ru.spiritus.notification.port.out.TopicMuteReader;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** #621: выборка mute темы на реальных строках (H2): тема сообщения, General, истёкший mute, не-форум. */
@SpringBootTest
@ActiveProfiles("test")
class TopicMuteIntegrationTest {
    @Autowired TopicMuteReader reader;
    @Autowired JdbcTemplate jdbc;

    private UUID chat(boolean forum) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into chats (id, is_forum) values (?, ?)", id, forum);
        return id;
    }

    private UUID topic(UUID chatId, boolean general) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into chat_topics (id, chat_id, is_general) values (?, ?, ?)", id, chatId, general);
        return id;
    }

    private UUID message(UUID topicId) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into messages (id, topic_id) values (?, ?)", id, topicId);
        return id;
    }

    private void mute(UUID topicId, UUID userId, Instant until) {
        jdbc.update("insert into chat_topic_mutes (topic_id, user_id, muted_until) values (?, ?, ?)",
                topicId, userId, Timestamp.from(until));
    }

    @Test
    void messageInMutedTopicIsMuted() {
        UUID chat = chat(true), user = UUID.randomUUID(), other = UUID.randomUUID();
        UUID idea = topic(chat, false), bugs = topic(chat, false);
        mute(idea, user, Instant.now().plusSeconds(3600));
        mute(bugs, other, Instant.now().plusSeconds(3600));
        var muted = reader.mutedUntilByUserId(message(idea), chat);
        assertEquals(java.util.Set.of(user), muted.keySet());
    }

    @Test
    void messageWithoutTopicUsesMutedGeneral() {
        UUID chat = chat(true), user = UUID.randomUUID();
        UUID general = topic(chat, true), idea = topic(chat, false);
        mute(general, user, Instant.now().plusSeconds(3600));
        assertTrue(reader.mutedUntilByUserId(message(null), chat).containsKey(user));
        // сообщение в другой теме General-mute не затрагивает
        assertTrue(reader.mutedUntilByUserId(message(idea), chat).isEmpty());
    }

    @Test
    void expiredMuteIsIgnored() {
        UUID chat = chat(true), user = UUID.randomUUID();
        UUID idea = topic(chat, false);
        mute(idea, user, Instant.now().minusSeconds(60));
        assertTrue(reader.mutedUntilByUserId(message(idea), chat).isEmpty());
    }

    @Test
    void nonForumChatIgnoresLeftoverMutes() {
        UUID chat = chat(false), user = UUID.randomUUID();
        UUID general = topic(chat, true), idea = topic(chat, false);
        mute(general, user, Instant.now().plusSeconds(3600));
        mute(idea, user, Instant.now().plusSeconds(3600));
        assertTrue(reader.mutedUntilByUserId(message(null), chat).isEmpty());
        assertTrue(reader.mutedUntilByUserId(message(idea), chat).isEmpty());
    }
}
