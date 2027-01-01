package ru.spiritus.botapi;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #696: editMessageText/ReplyMarkup, deleteMessage, sendChatAction, команды, getChat — по заглушке внутреннего API app. */
class BotMethodsTest extends AbstractBotApiTest {
    static final String SECRET = "stub-secret";
    static final HttpServer APP;
    static final AtomicInteger RESPONSE_CODE = new AtomicInteger(200);
    /** «METHOD uri body» — все запросы к заглушке. */
    static final List<String> CALLS = new CopyOnWriteArrayList<>();
    static final UUID MSG = UUID.fromString("00000000-0000-0000-0000-0000000000d1");

    static {
        try {
            APP = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        APP.createContext("/internal/bots/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            CALLS.add(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + body);
            int code = RESPONSE_CODE.get();
            String out;
            if (code >= 400) {
                out = "{\"code\":\"err\",\"message\":\"message is not modified\"}";
            } else if (ex.getRequestMethod().equals("PATCH")) {
                out = "{\"messageId\":\"" + MSG + "\",\"chatId\":\"" + CHAT + "\",\"chatSeq\":42,"
                        + "\"createdAt\":\"2026-12-31T10:00:00Z\",\"replyMarkup\":null,\"editedAt\":\"2026-12-31T10:05:00Z\"}";
            } else if (ex.getRequestMethod().equals("GET")) {
                out = "[{\"command\":\"start\",\"description\":\"Go\"}]";
            } else {
                out = "";
                code = 204;
            }
            byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(code, code == 204 ? -1 : bytes.length);
            if (code != 204) ex.getResponseBody().write(bytes);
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
        RESPONSE_CODE.set(200);
        CALLS.clear();
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 42)", MSG, CHAT);
    }

    private ResultActions call(String method, String body) throws Exception {
        return mvc.perform(post("/bot" + TOKEN + "/" + method).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void editMessageTextFormatsAndReturnsMessage() throws Exception {
        call("editMessageText", "{\"chat_id\":333,\"message_id\":42,\"text\":\"<b>new</b>\",\"parse_mode\":\"HTML\","
                + "\"reply_markup\":{\"inline_keyboard\":[[{\"text\":\"A\",\"callback_data\":\"a\"}]]}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(42))
                .andExpect(jsonPath("$.result.text").value("new"))
                .andExpect(jsonPath("$.result.entities[0].type").value("bold"))
                .andExpect(jsonPath("$.result.edit_date").value(1798711500L));
        assertEquals(1, CALLS.size());
        String c = CALLS.get(0);
        assertTrue(c.startsWith("PATCH /internal/bots/" + BOT + "/messages/" + MSG), c);
        assertTrue(c.contains("\"text\":\"**new**\""), c);
        assertTrue(c.contains("\"markupOnly\":false"), c);
        assertTrue(c.contains("inline_keyboard"), c);
    }

    @Test
    void editMessageReplyMarkupOnlyChangesButtons() throws Exception {
        call("editMessageReplyMarkup", "{\"chat_id\":333,\"message_id\":42}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(42));
        assertTrue(CALLS.get(0).contains("\"markupOnly\":true"), CALLS.get(0));
        assertTrue(!CALLS.get(0).contains("\"text\""), CALLS.get(0));
    }

    @Test
    void editValidation() throws Exception {
        call("editMessageText", "{\"chat_id\":333,\"message_id\":7,\"text\":\"x\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message to edit not found"));
        call("editMessageText", "{\"chat_id\":333,\"message_id\":42}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message text is empty"));
        call("editMessageText", "{\"chat_id\":333,\"message_id\":42,\"text\":\"x\",\"reply_markup\":{\"foo\":1}}")
                .andExpect(status().isBadRequest());
        call("editMessageText", "{\"inline_message_id\":\"abc\",\"text\":\"x\"}").andExpect(status().isBadRequest());
        assertEquals(0, CALLS.size());
    }

    @Test
    void appBadRequestIsPassedThrough() throws Exception {
        RESPONSE_CODE.set(400);
        call("editMessageText", "{\"chat_id\":333,\"message_id\":42,\"text\":\"same\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message is not modified"));
    }

    @Test
    void deleteMessage() throws Exception {
        call("deleteMessage", "{\"chat_id\":333,\"message_id\":42}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true));
        assertTrue(CALLS.get(0).startsWith("DELETE /internal/bots/" + BOT + "/messages/" + MSG + "?chatId=" + CHAT), CALLS.get(0));
        call("deleteMessage", "{\"chat_id\":333,\"message_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message to delete not found"));
    }

    @Test
    void sendChatActionBecomesTyping() throws Exception {
        call("sendChatAction", "{\"chat_id\":333,\"action\":\"upload_photo\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true));
        assertTrue(CALLS.get(0).startsWith("POST /internal/bots/" + BOT + "/typing"), CALLS.get(0));
        assertTrue(CALLS.get(0).contains(CHAT.toString()));
        call("sendChatAction", "{\"chat_id\":333}").andExpect(status().isBadRequest());
    }

    @Test
    void commandsRoundTrip() throws Exception {
        call("setMyCommands", "{\"commands\":[{\"command\":\"start\",\"description\":\"Go\"}],"
                + "\"scope\":{\"type\":\"all_private_chats\"},\"language_code\":\"ru\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        String put = CALLS.get(0);
        assertTrue(put.startsWith("PUT /internal/bots/" + BOT + "/commands?scope=DEFAULT&language=ru"), put);
        assertTrue(put.contains("\"command\":\"start\""), put);

        call("getMyCommands", "{}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result[0].command").value("start"))
                .andExpect(jsonPath("$.result[0].description").value("Go"));

        call("setMyCommands", "{\"commands\":[],\"scope\":{\"type\":\"chat\",\"chat_id\":333}}").andExpect(status().isOk());
        assertTrue(CALLS.get(2).startsWith("PUT /internal/bots/" + BOT + "/commands?scope=CHAT&chatId=" + CHAT), CALLS.get(2));

        call("deleteMyCommands", "{}").andExpect(status().isOk());
        assertTrue(CALLS.get(3).startsWith("DELETE /internal/bots/" + BOT + "/commands?scope=DEFAULT"), CALLS.get(3));

        call("setMyCommands", "{\"commands\":\"nope\"}").andExpect(status().isBadRequest());
        call("setMyCommands", "{\"commands\":[],\"scope\":{\"type\":\"chat\",\"chat_id\":999}}").andExpect(status().isBadRequest());
        StringBuilder many = new StringBuilder("{\"commands\":[");
        for (int i = 0; i < 101; i++) many.append(i > 0 ? "," : "").append("{\"command\":\"c").append(i).append("\",\"description\":\"d\"}");
        call("setMyCommands", many.append("]}").toString()).andExpect(status().isBadRequest());
        assertEquals(4, CALLS.size());
    }

    @Test
    void getChatForPrivateGroupAndUnknown() throws Exception {
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", CHAT, BOT);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", CHAT, HUMAN);
        call("getChat", "{\"chat_id\":333}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.id").value(333))
                .andExpect(jsonPath("$.result.type").value("private"))
                .andExpect(jsonPath("$.result.first_name").value("Alice"))
                .andExpect(jsonPath("$.result.username").value("alice"));

        UUID group = UUID.randomUUID();
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 444, 'GROUP', 'Team')", group);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", group, BOT);
        call("getChat", "{\"chat_id\":444}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.type").value("group"))
                .andExpect(jsonPath("$.result.title").value("Team"));

        // бот не участник
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 555, 'GROUP', 'Other')", UUID.randomUUID());
        call("getChat", "{\"chat_id\":555}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        // SECRET
        UUID secret = UUID.randomUUID();
        jdbc.update("INSERT INTO chats (id, tg_num, type) VALUES (?, 666, 'SECRET')", secret);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", secret, BOT);
        call("getChat", "{\"chat_id\":666}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
    }
}
