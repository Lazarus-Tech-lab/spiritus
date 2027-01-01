package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** Общая база: H2 + тестовый schema.sql, RabbitTemplate замокан, один бот (token) и один человек в личке. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
abstract class AbstractBotApiTest {
    static final String TOKEN = "111:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw";
    static final UUID BOT = UUID.fromString("00000000-0000-0000-0000-0000000000b0");
    static final UUID HUMAN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID CHAT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired BotStore store;
    @Autowired BotUpdatesListener listener;
    @MockitoBean RabbitTemplate rabbit;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM bot_updates");
        jdbc.update("DELETE FROM bots");
        jdbc.update("DELETE FROM messages");
        jdbc.update("DELETE FROM chat_topics");
        jdbc.update("DELETE FROM chat_participants");
        jdbc.update("DELETE FROM chats");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, tg_num, username, display_name, kind) VALUES (?, 111, 'testbot', 'Test Bot', 'BOT')", BOT);
        jdbc.update("INSERT INTO users (id, tg_num, username, display_name, kind) VALUES (?, 222, 'alice', 'Alice', 'USER')", HUMAN);
        jdbc.update("INSERT INTO chats (id, tg_num, type) VALUES (?, 333, 'DIRECT')", CHAT);
        jdbc.update("INSERT INTO bots (user_id, token_hash, inline_enabled, privacy_mode) VALUES (?, ?, TRUE, FALSE)",
                BOT, BotStore.hash(TOKEN));
    }

    ObjectNode messageEvent(int seq, String text) {
        ObjectNode e = json.createObjectNode();
        e.put("messageId", UUID.randomUUID().toString());
        e.put("chatId", CHAT.toString());
        e.put("chatSeq", seq);
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("text", text);
        e.put("createdAt", "2026-12-31T10:00:00Z");
        return e;
    }

    void deliver(String type, JsonNode body) {
        listener.handle("bot.update." + type, body);
    }

    void insertRaw(long updateId, String type, Instant createdAt) {
        jdbc.update("INSERT INTO bot_updates (bot_user_id, update_id, type, payload, created_at) VALUES (?,?,?,?,?)",
                BOT, updateId, type, "{\"update_id\":" + updateId + "}", Timestamp.from(createdAt));
    }
}
