package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #716: половина bot-api сквозного пути на настоящем RabbitMQ. Сторона app — RabbitTemplate (события в spiritus.events,
 * чтение очередей ответов), «живой бот» — вызовы Bot API через MockMvc. Вторая половина — BotRabbitRoundTripIntegrationTest в app.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BotApiRabbitIntegrationTest {
    static final String TOKEN = "111:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw";
    static final UUID BOT = UUID.fromString("00000000-0000-0000-0000-0000000000b0");
    static final UUID HUMAN = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID CHAT = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    @Container
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired RabbitTemplate rabbit;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM bot_updates");
        jdbc.update("DELETE FROM bots");
        jdbc.update("DELETE FROM chats");
        jdbc.update("DELETE FROM users");
        jdbc.update("INSERT INTO users (id, tg_num, username, display_name, kind) VALUES (?, 111, 'testbot', 'Test Bot', 'BOT')", BOT);
        jdbc.update("INSERT INTO users (id, tg_num, username, display_name, kind) VALUES (?, 222, 'alice', 'Alice', 'USER')", HUMAN);
        jdbc.update("INSERT INTO chats (id, tg_num, type) VALUES (?, 333, 'DIRECT')", CHAT);
        jdbc.update("INSERT INTO bots (user_id, token_hash, inline_enabled, privacy_mode) VALUES (?, ?, TRUE, FALSE)",
                BOT, BotStore.hash(TOKEN));
        rabbit.execute(ch -> ch.queuePurge(RabbitConfig.BOT_CALLBACK_ANSWERS_QUEUE));
        rabbit.execute(ch -> ch.queuePurge(RabbitConfig.BOT_INLINE_ANSWERS_QUEUE));
    }

    /** Живой бот: getUpdates?timeout=0 в цикле, пока событие не пройдёт bot-updates -> bot_updates. */
    private JsonNode pollUpdate(String type) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            String body = mvc.perform(get("/bot" + TOKEN + "/getUpdates").param("timeout", "0"))
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            for (JsonNode u : json.readTree(body).path("result")) {
                if (u.has(type)) return u;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("update " + type + " не дошёл до getUpdates за 5 с");
    }

    private JsonNode receive(String queue) throws Exception {
        Message m = rabbit.receive(queue, 5000);
        assertNotNull(m, "в " + queue + " нет ответа за 5 с");
        return json.readTree(new String(m.getBody(), StandardCharsets.UTF_8));
    }

    @Test
    void callbackQueryReachesBotAndAnswerReachesQueue() throws Exception {
        UUID callbackId = UUID.randomUUID();
        ObjectNode e = json.createObjectNode();
        e.put("callbackId", callbackId.toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("chatId", CHAT.toString());
        e.put("messageId", UUID.randomUUID().toString());
        e.put("chatSeq", 7);
        e.put("data", "yes");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        rabbit.convertAndSend(RabbitConfig.EXCHANGE, "bot.update.callback_query", e);

        JsonNode cq = pollUpdate("callback_query").get("callback_query");
        assertEquals(callbackId.toString(), cq.get("id").asText());
        assertEquals("yes", cq.get("data").asText());
        assertEquals(7, cq.get("message").get("message_id").asLong());

        mvc.perform(post("/bot" + TOKEN + "/answerCallbackQuery").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("callback_query_id", cq.get("id").asText()).param("text", "Готово").param("show_alert", "true")
                .param("url", "https://t.me/x"));

        JsonNode answer = receive(RabbitConfig.BOT_CALLBACK_ANSWERS_QUEUE);
        assertEquals(callbackId.toString(), answer.get("callbackId").asText());
        assertEquals("Готово", answer.get("text").asText());
        assertTrue(answer.get("showAlert").asBoolean());
        assertEquals("https://t.me/x", answer.get("url").asText());
    }

    /** #736: app шлёт __TypeId__ своего класса, которого в bot-api нет — событие всё равно доходит до бота. */
    @Test
    void updateWithAppTypeIdHeaderIsAccepted() throws Exception {
        UUID callbackId = UUID.randomUUID();
        String body = """
                {"callbackId":"%s","botUserId":"%s","fromUserId":"%s","chatId":"%s","messageId":"%s",
                 "chatSeq":3,"data":"typed","createdAt":"2026-12-31T10:00:00Z"}"""
                .formatted(callbackId, BOT, HUMAN, CHAT, UUID.randomUUID());
        org.springframework.amqp.core.MessageProperties props = new org.springframework.amqp.core.MessageProperties();
        props.setContentType("application/json");
        props.setHeader("__TypeId__", "ru.spiritus.application.port.out.BotUpdatePublisher$CallbackQuery");
        rabbit.send(RabbitConfig.EXCHANGE, "bot.update.callback_query",
                new Message(body.getBytes(StandardCharsets.UTF_8), props));

        JsonNode cq = pollUpdate("callback_query").get("callback_query");
        assertEquals(callbackId.toString(), cq.get("id").asText());
        assertEquals("typed", cq.get("data").asText());
    }

    @Test
    void inlineQueryReachesBotAndAnswerReachesQueue() throws Exception {
        UUID queryId = UUID.randomUUID();
        ObjectNode e = json.createObjectNode();
        e.put("queryId", queryId.toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("query", "кот");
        e.put("offset", "");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        rabbit.convertAndSend(RabbitConfig.EXCHANGE, "bot.update.inline_query", e);

        JsonNode iq = pollUpdate("inline_query").get("inline_query");
        assertEquals(queryId.toString(), iq.get("id").asText());
        assertEquals("кот", iq.get("query").asText());

        String content = """
                {"inline_query_id":"%s","results":[{"type":"article","id":"a1","title":"T",
                 "input_message_content":{"message_text":"hello"}}]}""".formatted(iq.get("id").asText());
        mvc.perform(post("/bot" + TOKEN + "/answerInlineQuery").contentType(MediaType.APPLICATION_JSON).content(content));

        JsonNode answer = receive(RabbitConfig.BOT_INLINE_ANSWERS_QUEUE);
        assertEquals(queryId.toString(), answer.get("queryId").asText());
        assertEquals(1, answer.get("results").size());
        assertEquals("a1", answer.get("results").get(0).get("id").asText());
        assertEquals("hello", answer.get("results").get(0).get("message").get("text").asText());
    }
}
