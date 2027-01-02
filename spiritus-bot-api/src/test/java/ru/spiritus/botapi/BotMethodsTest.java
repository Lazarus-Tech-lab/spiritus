package ru.spiritus.botapi;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MvcResult;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #696: editMessageText/ReplyMarkup, deleteMessage, sendChatAction, команды, getChat — по заглушке внутреннего API app. */
class BotMethodsTest extends AbstractBotApiTest {
    static final String SECRET = "stub-secret";
    static final HttpServer APP;
    static final AtomicInteger RESPONSE_CODE = new AtomicInteger(200);
    /** #752: getChatMember отдаёт ограниченного участника. */
    static final java.util.concurrent.atomic.AtomicBoolean RESTRICTED_MEMBER = new java.util.concurrent.atomic.AtomicBoolean();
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
            } else if (ex.getRequestMethod().equals("GET") && ex.getRequestURI().getPath().endsWith("/profile")) {
                out = "{\"name\":\"Test Bot\",\"description\":\"D\",\"shortDescription\":\"S\"}";
            } else if (ex.getRequestMethod().equals("GET") && ex.getRequestURI().getPath().contains("/members/")) {
                String path = ex.getRequestURI().getPath();
                String uid = path.substring(path.lastIndexOf('/') + 1);
                out = RESTRICTED_MEMBER.get()
                        ? "{\"userId\":\"" + uid + "\",\"status\":\"restricted\",\"restrictions\":{\"canSendMessages\":true,"
                            + "\"canSendMedia\":false,\"canSendPolls\":true,\"canSendOther\":false,\"untilDate\":\"2027-01-05T10:00:00Z\"}}"
                        : "{\"userId\":\"" + uid + "\",\"status\":\"administrator\"}";
            } else if (ex.getRequestMethod().equals("GET") && ex.getRequestURI().getPath().endsWith("/admins")) {
                out = "[{\"userId\":\"" + HUMAN + "\",\"status\":\"creator\"},{\"userId\":\"" + BOT + "\",\"status\":\"administrator\"}]";
            } else if (ex.getRequestMethod().equals("GET") && ex.getRequestURI().getPath().endsWith("/member-count")) {
                out = "{\"count\":5}";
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
        RESTRICTED_MEMBER.set(false);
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

    /** #752: getChatMember ограниченного — status=restricted, is_member, can_send_*, until_date. */
    @Test
    void getChatMemberRestricted() throws Exception {
        UUID group = UUID.randomUUID();
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 778, 'GROUP', 'Team')", group);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", group, BOT);
        RESTRICTED_MEMBER.set(true);
        call("getChatMember", "{\"chat_id\":778,\"user_id\":222}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("restricted"))
                .andExpect(jsonPath("$.result.is_member").value(true))
                .andExpect(jsonPath("$.result.can_send_messages").value(true))
                .andExpect(jsonPath("$.result.can_send_photos").value(false))
                .andExpect(jsonPath("$.result.can_send_voice_notes").value(false))
                .andExpect(jsonPath("$.result.can_send_polls").value(true))
                .andExpect(jsonPath("$.result.can_send_other_messages").value(false))
                .andExpect(jsonPath("$.result.until_date").value(java.time.Instant.parse("2027-01-05T10:00:00Z").getEpochSecond()));
    }

    @Test
    void chatMemberMethods() throws Exception {
        UUID channel = UUID.randomUUID();
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 777, 'CHANNEL', 'News')", channel);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", channel, BOT);
        call("getChatMember", "{\"chat_id\":777,\"user_id\":222}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.status").value("administrator"))
                .andExpect(jsonPath("$.result.user.id").value(222))
                .andExpect(jsonPath("$.result.can_post_messages").value(true))
                .andExpect(jsonPath("$.result.can_be_edited").value(false));
        assertTrue(CALLS.get(0).startsWith("GET /internal/bots/" + BOT + "/chats/" + channel + "/members/" + HUMAN), CALLS.get(0));
        call("getChatAdministrators", "{\"chat_id\":777}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].status").value("creator"))
                .andExpect(jsonPath("$.result[0].is_anonymous").value(false))
                .andExpect(jsonPath("$.result[1].user.is_bot").value(true));
        call("getChatMemberCount", "{\"chat_id\":777}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(5));

        // бот не участник / SECRET / неизвестный пользователь
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 888, 'GROUP', 'Other')", UUID.randomUUID());
        call("getChatMember", "{\"chat_id\":888,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        call("getChatAdministrators", "{\"chat_id\":888}").andExpect(status().isBadRequest());
        call("getChatMemberCount", "{\"chat_id\":888}").andExpect(status().isBadRequest());
        call("getChatMember", "{\"chat_id\":777,\"user_id\":999999}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: user not found"));
        RESPONSE_CODE.set(404);
        call("getChatMemberCount", "{\"chat_id\":777}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
    }

    // ---- #735: имя и описания ----

    @Test
    void setAndGetNameAndDescriptions() throws Exception {
        call("setMyName", "{\"name\":\"New Name\"}").andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        assertTrue(CALLS.get(0).startsWith("PUT /internal/bots/" + BOT + "/profile"), CALLS.get(0));
        assertTrue(CALLS.get(0).contains("\"name\":\"New Name\""), CALLS.get(0));
        call("setMyDescription", "{\"description\":\"About me\"}").andExpect(status().isOk());
        assertTrue(CALLS.get(1).contains("\"description\":\"About me\""), CALLS.get(1));
        call("setMyShortDescription", "{\"short_description\":\"Short\"}").andExpect(status().isOk());
        assertTrue(CALLS.get(2).contains("\"shortDescription\":\"Short\""), CALLS.get(2));
        call("setMyDescription", "{}").andExpect(status().isOk()); // пусто — очистка
        assertTrue(CALLS.get(3).contains("\"description\":\"\""), CALLS.get(3));

        call("getMyName", "{}").andExpect(jsonPath("$.result.name").value("Test Bot"));
        call("getMyDescription", "{}").andExpect(jsonPath("$.result.description").value("D"));
        call("getMyShortDescription", "{}").andExpect(jsonPath("$.result.short_description").value("S"));
    }

    @Test
    void nameAndDescriptionLimits() throws Exception {
        call("setMyName", "{\"name\":\"" + "n".repeat(65) + "\"}").andExpect(status().isBadRequest());
        call("setMyName", "{\"name\":\" \"}").andExpect(status().isBadRequest());
        call("setMyDescription", "{\"description\":\"" + "d".repeat(513) + "\"}").andExpect(status().isBadRequest());
        call("setMyShortDescription", "{\"short_description\":\"" + "s".repeat(121) + "\"}").andExpect(status().isBadRequest());
        call("setMyName", "{\"name\":\"" + "n".repeat(64) + "\"}").andExpect(status().isOk());
        call("setMyDescription", "{\"description\":\"" + "d".repeat(512) + "\"}").andExpect(status().isOk());
        call("setMyShortDescription", "{\"short_description\":\"" + "s".repeat(120) + "\"}").andExpect(status().isOk());
        assertEquals(3, CALLS.size());
    }

    @Test
    void languageCodeIsAcceptedButChangesNothing() throws Exception {
        call("setMyName", "{\"name\":\"X\",\"language_code\":\"ru\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value(true));
        call("setMyDescription", "{\"description\":\"X\",\"language_code\":\"ru\"}").andExpect(status().isOk());
        call("setMyShortDescription", "{\"short_description\":\"X\",\"language_code\":\"ru\"}").andExpect(status().isOk());
        assertEquals(0, CALLS.size());
        call("getMyName", "{\"language_code\":\"ru\"}").andExpect(jsonPath("$.result.name").value("Test Bot"));
    }

    @Test
    void languageCodeReachesAppUnchanged() throws Exception {
        call("setMyCommands", "{\"commands\":[],\"language_code\":\"a%b\"}").andExpect(status().isOk());
        String uri = CALLS.get(0).split(" ")[1];
        assertTrue(uri.contains("language=a%25b"), uri);
        assertEquals("a%b", java.net.URI.create(uri).getQuery().replaceAll(".*language=", ""));
    }

    // ---- #735: logOut / close ----

    @Test
    void logOutClearsWebhookKeepsQueueAndReleasesLongPoll() throws Exception {
        jdbc.update("UPDATE bots SET webhook_url = 'https://example.com/hook' WHERE user_id = ?", BOT);
        insertRaw(5, "message", java.time.Instant.now());
        call("close", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        assertEquals("https://example.com/hook", jdbc.queryForObject("SELECT webhook_url FROM bots WHERE user_id = ?", String.class, BOT));
        call("logOut", "{}").andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        assertEquals(null, jdbc.queryForObject("SELECT webhook_url FROM bots WHERE user_id = ?", String.class, BOT));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bot_updates", Integer.class));
    }

    @Test
    void closeAndLogOutFinishWaitingGetUpdates() throws Exception {
        for (String method : new String[]{"close", "logOut"}) {
            MvcResult pending = mvc.perform(post("/bot" + TOKEN + "/getUpdates").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"timeout\":30,\"offset\":1000}")).andExpect(request().asyncStarted()).andReturn();
            call(method, "{}").andExpect(status().isOk());
            mvc.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(0));
        }
    }
}
