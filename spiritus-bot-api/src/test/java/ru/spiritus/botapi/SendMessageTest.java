package ru.spiritus.botapi;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #714: sendMessage через заглушку внутреннего API app: маппинг ответа и ошибок, лимит 429. */
class SendMessageTest extends AbstractBotApiTest {
    static final String SECRET = "stub-secret";
    static final HttpServer APP;
    static final AtomicInteger RESPONSE_CODE = new AtomicInteger(201);
    static final List<String> HEADERS = new CopyOnWriteArrayList<>();
    static final List<String> BODIES = new CopyOnWriteArrayList<>();

    static {
        try {
            APP = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        APP.createContext("/internal/bots/", ex -> {
            HEADERS.add(String.valueOf(ex.getRequestHeaders().getFirst(AppClient.HEADER)));
            BODIES.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            int code = RESPONSE_CODE.get();
            String body = code == 201
                    ? "{\"messageId\":\"" + UUID.randomUUID() + "\",\"chatId\":\"" + CHAT + "\",\"chatSeq\":42,\"createdAt\":\"2026-12-31T10:00:00Z\"}"
                    : "{\"code\":\"err\",\"message\":\"not allowed here\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(code, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        APP.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spiritus.app.url", () -> "http://127.0.0.1:" + APP.getAddress().getPort());
        r.add("spiritus.app.internal-secret", () -> SECRET);
    }

    @AfterAll
    static void stop() {
        APP.stop(0);
    }

    @Autowired RateLimiter limiter;

    @BeforeEach
    void reset() {
        limiter.reset();
        RESPONSE_CODE.set(201);
        HEADERS.clear();
        BODIES.clear();
    }

    private org.springframework.test.web.servlet.ResultActions send(long chatId, String text) throws Exception {
        return mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                .content("{\"chat_id\":" + chatId + ",\"text\":\"" + text + "\"}"));
    }

    @Test
    void returnsTelegramMessage() throws Exception {
        send(333, "Привет").andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.result.message_id").value(42))
                .andExpect(jsonPath("$.result.from.id").value(111))
                .andExpect(jsonPath("$.result.from.is_bot").value(true))
                .andExpect(jsonPath("$.result.chat.id").value(333))
                .andExpect(jsonPath("$.result.chat.type").value("private"))
                .andExpect(jsonPath("$.result.text").value("Привет"));
        assertEquals(List.of(SECRET), HEADERS);
        assertEquals(true, BODIES.get(0).contains(CHAT.toString()));
    }

    @Test
    void htmlIsConvertedToRichMarkdown() throws Exception {
        mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chat_id\":333,\"text\":\"<b>hi</b> <i>you</i>\",\"parse_mode\":\"HTML\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.text").value("hi you"))
                .andExpect(jsonPath("$.result.entities[0].type").value("bold"))
                .andExpect(jsonPath("$.result.entities[0].offset").value(0))
                .andExpect(jsonPath("$.result.entities[0].length").value(2))
                .andExpect(jsonPath("$.result.entities[1].type").value("italic"));
        assertEquals(true, BODIES.get(0).contains("\"text\":\"**hi** __you__\""), BODIES.get(0));
    }

    @Test
    void brokenHtmlIsSentAsIs() throws Exception {
        mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chat_id\":333,\"text\":\"<b>oops\",\"parse_mode\":\"HTML\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.text").value("<b>oops"));
        assertEquals(true, BODIES.get(0).contains("\"text\":\"<b>oops\""), BODIES.get(0));
    }

    @Test
    void replyMarkupAndReplyAreForwarded() throws Exception {
        UUID reply = UUID.randomUUID();
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 7)", reply, CHAT);
        mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chat_id\":333,\"text\":\"x\",\"reply_parameters\":{\"message_id\":7},"
                                + "\"reply_markup\":{\"inline_keyboard\":[[{\"text\":\"A\",\"callback_data\":\"a\"}]]}}"))
                .andExpect(status().isOk());
        String body = BODIES.get(0);
        assertEquals(true, body.contains("\"replyToMessageId\":\"" + reply + "\""), body);
        assertEquals(true, body.contains("inline_keyboard"), body);
        // form-encoded: reply_markup приходит строкой JSON
        mvc.perform(post("/bot" + TOKEN + "/sendMessage").param("chat_id", "333").param("text", "y")
                        .param("reply_to_message_id", "7").param("reply_markup", "{\"remove_keyboard\":true}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void badReplyMarkupAndUnknownReplyAre400() throws Exception {
        for (String markup : List.of("{\"foo\":1}", "[1]", "{\"inline_keyboard\":[1]}",
                "{\"inline_keyboard\":[[{\"text\":\"" + "x".repeat(9000) + "\"}]]}")) {
            mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"chat_id\":333,\"text\":\"x\",\"reply_markup\":" + markup + "}"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(post("/bot" + TOKEN + "/sendMessage").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chat_id\":333,\"text\":\"x\",\"reply_to_message_id\":999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message to be replied not found"));
        assertEquals(0, HEADERS.size());
    }

    @Test
    void unknownChatIs400() throws Exception {
        send(999, "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        assertEquals(0, HEADERS.size());
    }

    @Test
    void emptyTextIs400() throws Exception {
        send(333, "  ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message text is empty"));
    }

    @Test
    void forbiddenFromAppIs403() throws Exception {
        RESPONSE_CODE.set(403);
        send(333, "x").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error_code").value(403))
                .andExpect(jsonPath("$.description").value("Forbidden: not allowed here"));
    }

    @Test
    void appNotFoundIsChatNotFound() throws Exception {
        RESPONSE_CODE.set(404);
        send(333, "x").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
    }

    @Test
    void secondCallInSamePrivateChatIs429() throws Exception {
        send(333, "one").andExpect(status().isOk());
        send(333, "two").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error_code").value(429))
                .andExpect(jsonPath("$.description").value("Too Many Requests: retry after 1"))
                .andExpect(jsonPath("$.parameters.retry_after").value(1));
        assertEquals(1, HEADERS.size());
    }
}
