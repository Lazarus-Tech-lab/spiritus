package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.BotCallbackService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #690: фундамент ботов — kind, поиск/присутствие/звонки, chat_seq, reply_markup, callback, bot-commands, features. */
@SpringBootTest(properties = "spiritus.bots.callback-timeout-ms=300")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BotFoundationIntegrationTest {

    /** Подмена Rabbit: запоминает обновления, брокер не нужен. */
    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        RecordingPublisher recordingBotUpdatePublisher() { return new RecordingPublisher(); }
    }

    static class RecordingPublisher implements BotUpdatePublisher {
        final List<CallbackQuery> sent = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { sent.add(update); }
        @Override public void publishMessage(MessageUpdate update) { }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    private static final String MARKUP =
            "{\"inline_keyboard\":[[{\"text\":\"Да\",\"callback_data\":\"yes\"},{\"text\":\"Сайт\",\"url\":\"https://e.org\"},"
                    + "{\"text\":\"Копия\",\"copy_text\":{\"text\":\"abc\"},\"future_field\":1}]]}";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired MessageRepository messages;
    @Autowired RecordingPublisher publisher;
    @Autowired BotCallbackService callbacks;

    private record Auth(String token, String userId) {}
    private record Setup(Auth alice, User bot, String chatId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private Auth register(String username) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode b = json(r);
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private User newBot(String prefix, UserKind kind) {
        String name = kind == UserKind.BOT ? prefix + sfx() + "bot" : prefix + sfx();
        User u = users.save(User.createOfKind(kind, name, "Bot " + prefix, "hash"));
        if (kind == UserKind.BOT) bots.save(Bot.create(u, null, null, "test bot"));
        return u;
    }

    /** alice + бот + DIRECT-чат alice↔бот. */
    private Setup setup(UserKind kind) throws Exception {
        Auth alice = register("al" + sfx());
        User bot = newBot("nb", kind);
        String chatId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bot.getId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        return new Setup(alice, bot, chatId);
    }

    private Message botMessage(Setup s, String markup) {
        return messages.save(Message.create(UUID.fromString(s.chatId()), s.bot().getId(), "pick").withReplyMarkup(markup));
    }

    @Test
    void kindInResponses() throws Exception {
        Setup s = setup(UserKind.BOT);
        mockMvc.perform(get("/api/users/{id}", s.bot().getId()).header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("BOT")).andExpect(jsonPath("$.isBot").value(true))
                .andExpect(jsonPath("$.isSystem").value(false));
        mockMvc.perform(get("/api/users/{id}", s.alice().userId()).header("Authorization", bearer(s.alice())))
                .andExpect(jsonPath("$.kind").value("USER")).andExpect(jsonPath("$.isBot").value(false));
        JsonNode chat = json(mockMvc.perform(get("/api/chats/{c}", s.chatId()).header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk()).andReturn());
        boolean found = false;
        for (JsonNode p : chat.get("participants")) {
            if (p.get("userId").asText().equals(s.bot().getId().toString())) {
                found = true;
                assertEquals("BOT", p.get("kind").asText());
                assertTrue(p.get("isBot").asBoolean());
            }
        }
        assertTrue(found);
        User sys = newBot("sy", UserKind.SYSTEM);
        mockMvc.perform(get("/api/users/{id}", sys.getId()).header("Authorization", bearer(s.alice())))
                .andExpect(jsonPath("$.kind").value("SYSTEM")).andExpect(jsonPath("$.isSystem").value(true));
    }

    @Test
    void searchAndPresence() throws Exception {
        Setup s = setup(UserKind.BOT);
        String name = s.bot().getUsername();
        // префикс бота не находит
        JsonNode byPrefix = json(mockMvc.perform(get("/api/users/search").param("q", name.substring(0, name.length() - 3))
                        .header("Authorization", bearer(s.alice()))).andExpect(status().isOk()).andReturn());
        for (JsonNode u : byPrefix) assertNotEquals(name, u.get("username").asText());
        // точный username бота (в любом регистре) находит
        JsonNode exact = json(mockMvc.perform(get("/api/users/search").param("q", "@" + name.toUpperCase())
                        .header("Authorization", bearer(s.alice()))).andExpect(status().isOk()).andReturn());
        assertEquals(1, exact.size());
        assertEquals(name, exact.get(0).get("username").asText());
        assertFalse(exact.get(0).get("online").asBoolean());
        assertTrue(exact.get(0).get("lastSeenAt").isNull());
        // SYSTEM не находится даже по точному имени
        User sys = newBot("sy", UserKind.SYSTEM);
        assertEquals(0, json(mockMvc.perform(get("/api/users/search").param("q", sys.getUsername())
                .header("Authorization", bearer(s.alice()))).andReturn()).size());
        // в контакты бота/системного добавить нельзя
        mockMvc.perform(put("/api/users/{id}/contact", s.bot().getId()).header("Authorization", bearer(s.alice())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void callForbidden() throws Exception {
        Setup s = setup(UserKind.BOT);
        mockMvc.perform(post("/api/calls").header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void usernameReserved() throws Exception {
        for (String name : new String[]{"mybot" + sfx().substring(0, 0), "Some" + sfx() + "BOT"}) {
            mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"username\":\"" + name + "\",\"displayName\":\"x\",\"password\":\"password123\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("username ending with \"bot\" is reserved for bots"));
        }
    }

    @Test
    void chatSeqMonotonic() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message first = botMessage(s, null);
        assertEquals(1L, first.getChatSeq());
        long prev = 1;
        for (int i = 0; i < 3; i++) {
            JsonNode m = json(mockMvc.perform(post("/api/chats/{c}/messages", s.chatId()).header("Authorization", bearer(s.alice()))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi " + i + "\"}"))
                    .andExpect(status().isCreated()).andReturn());
            long seq = m.get("chatSeq").asLong();
            assertEquals(prev + 1, seq);
            prev = seq;
        }
        // правка не меняет номер
        UUID id = UUID.fromString(json(mockMvc.perform(post("/api/chats/{c}/messages", s.chatId())
                        .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"e\"}"))
                .andReturn()).get("id").asText());
        long seq = messages.findById(id).orElseThrow().getChatSeq();
        mockMvc.perform(patch("/api/chats/{c}/messages/{m}", s.chatId(), id).header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"edited\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.chatSeq").value(seq));
        // номера в другом чате независимы
        Setup other = setup(UserKind.BOT);
        assertEquals(1L, botMessage(other, null).getChatSeq());
    }

    @Test
    void replyMarkupRoundTrip() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = botMessage(s, MARKUP);
        JsonNode got = json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", s.chatId(), m.getId())
                .header("Authorization", bearer(s.alice()))).andExpect(status().isOk()).andReturn());
        assertEquals(objectMapper.readTree(MARKUP), got.get("replyMarkup"));
        JsonNode list = json(mockMvc.perform(get("/api/chats/{c}/messages", s.chatId())
                .header("Authorization", bearer(s.alice()))).andExpect(status().isOk()).andReturn());
        JsonNode items = list.isArray() ? list : list.get("items");
        assertEquals(objectMapper.readTree(MARKUP), items.get(0).get("replyMarkup"));
        // обычное сообщение — без разметки; клиент поставить её не может
        JsonNode plain = json(mockMvc.perform(post("/api/chats/{c}/messages", s.chatId()).header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\",\"replyMarkup\":" + MARKUP + "}"))
                .andExpect(status().isCreated()).andReturn());
        assertTrue(plain.get("replyMarkup").isNull());
    }

    private UUID postCallback(Setup s, Message m, String data, org.springframework.test.web.servlet.ResultActions[] out) throws Exception {
        int before = publisher.sent.size();
        out[0] = mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"" + data + "\"}"));
        assertEquals(before + 1, publisher.sent.size());
        return publisher.sent.get(before).callbackId();
    }

    @Test
    void callbackAnswered() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = botMessage(s, MARKUP);
        var out = new org.springframework.test.web.servlet.ResultActions[1];
        UUID cb = postCallback(s, m, "yes", out);
        BotUpdatePublisher.CallbackQuery q = publisher.sent.get(publisher.sent.size() - 1);
        assertEquals(s.bot().getId(), q.botUserId());
        assertEquals(UUID.fromString(s.alice().userId()), q.fromUserId());
        assertEquals(m.getChatSeq(), q.chatSeq());
        assertEquals("yes", q.data());
        callbacks.complete(cb, new BotCallbackService.Answer("Принято", true, null));
        MvcResult async = out[0].andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(async)).andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Принято")).andExpect(jsonPath("$.showAlert").value(true));
    }

    /** #700: у сообщения «via @bot» автор — человек, но кнопки принадлежат via-боту: callback уходит ему. */
    @Test
    void callbackOnViaBotMessage() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = messages.save(Message.create(UUID.fromString(s.chatId()), UUID.fromString(s.alice().userId()), "via")
                .withViaBotId(s.bot().getId()).withReplyMarkup(MARKUP));
        var out = new org.springframework.test.web.servlet.ResultActions[1];
        UUID cb = postCallback(s, m, "yes", out);
        BotUpdatePublisher.CallbackQuery q = publisher.sent.get(publisher.sent.size() - 1);
        assertEquals(s.bot().getId(), q.botUserId());
        assertEquals(UUID.fromString(s.alice().userId()), q.fromUserId());
        callbacks.complete(cb, new BotCallbackService.Answer("Ок", false, null));
        MvcResult async = out[0].andExpect(request().asyncStarted()).andReturn();
        mockMvc.perform(asyncDispatch(async)).andExpect(status().isOk()).andExpect(jsonPath("$.text").value("Ок"));
        // viaBot в ответе API
        mockMvc.perform(get("/api/chats/{c}/messages/{m}", s.chatId(), m.getId()).header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.viaBot.id").value(s.bot().getId().toString()))
                .andExpect(jsonPath("$.viaBot.username").value(s.bot().getUsername()));
    }

    /** #715: сверх лимита — 429 err_rate_limited, бот события не получает. */
    @Test
    void callbackRateLimited() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = botMessage(s, MARKUP);
        Object oldPerSecond = org.springframework.test.util.ReflectionTestUtils.getField(callbacks, "ratePerSecond");
        Object oldPerMinute = org.springframework.test.util.ReflectionTestUtils.getField(callbacks, "ratePerMinute");
        org.springframework.test.util.ReflectionTestUtils.setField(callbacks, "ratePerSecond", 1000);
        org.springframework.test.util.ReflectionTestUtils.setField(callbacks, "ratePerMinute", 2);
        try {
            var out = new org.springframework.test.web.servlet.ResultActions[1];
            postCallback(s, m, "yes", out);
            postCallback(s, m, "yes", out);
            int before = publisher.sent.size();
            mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                            .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"data\":\"yes\"}"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("err_rate_limited"));
            assertEquals(before, publisher.sent.size());
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(callbacks, "ratePerSecond", oldPerSecond);
            org.springframework.test.util.ReflectionTestUtils.setField(callbacks, "ratePerMinute", oldPerMinute);
        }
    }

    @Test
    void callbackTimeout() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = botMessage(s, MARKUP);
        var out = new org.springframework.test.web.servlet.ResultActions[1];
        postCallback(s, m, "yes", out);
        MvcResult async = out[0].andExpect(request().asyncStarted()).andReturn();
        async.getAsyncResult(5000); // таймаут 300 мс → пустой ответ
        mockMvc.perform(asyncDispatch(async)).andExpect(status().isOk()).andExpect(content().json("{}", true));
    }

    @Test
    void callbackValidation() throws Exception {
        Setup s = setup(UserKind.BOT);
        Message m = botMessage(s, MARKUP);
        // нет такой кнопки / url-кнопка
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                        .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON).content("{\"data\":\"nope\"}"))
                .andExpect(status().isBadRequest());
        // слишком длинные данные
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                        .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"data\":\"" + "x".repeat(65) + "\"}"))
                .andExpect(status().isBadRequest());
        // автор — человек
        JsonNode mine = json(mockMvc.perform(post("/api/chats/{c}/messages", s.chatId()).header("Authorization", bearer(s.alice()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\"}")).andReturn());
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), mine.get("id").asText())
                        .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON).content("{\"data\":\"yes\"}"))
                .andExpect(status().isBadRequest());
        // не участник — 403
        Auth stranger = register("st" + sfx());
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                        .header("Authorization", bearer(stranger)).contentType(MediaType.APPLICATION_JSON).content("{\"data\":\"yes\"}"))
                .andExpect(status().isForbidden());
        // нет сообщения — 404
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), UUID.randomUUID())
                        .header("Authorization", bearer(s.alice())).contentType(MediaType.APPLICATION_JSON).content("{\"data\":\"yes\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void botCommands() throws Exception {
        Setup s = setup(UserKind.BOT);
        UUID chat = UUID.fromString(s.chatId());
        UUID bot = s.bot().getId();
        bots.saveCommand(new BotCommand(UUID.randomUUID(), bot, BotCommand.Scope.DEFAULT, null, null, "start", "Start"));
        bots.saveCommand(new BotCommand(UUID.randomUUID(), bot, BotCommand.Scope.DEFAULT, null, "ru", "start", "Начать"));
        bots.saveCommand(new BotCommand(UUID.randomUUID(), bot, BotCommand.Scope.CHAT, chat, null, "here", "Only here"));
        bots.saveCommand(new BotCommand(UUID.randomUUID(), bot, BotCommand.Scope.CHAT, UUID.randomUUID(), null, "elsewhere", "Not here"));

        mockMvc.perform(get("/api/chats/{c}/bot-commands", s.chatId()).header("Authorization", bearer(s.alice()))
                        .header("Accept-Language", "ru-RU,ru;q=0.9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].command").value("here"))
                .andExpect(jsonPath("$[1].command").value("start"))
                .andExpect(jsonPath("$[1].description").value("Начать"))
                .andExpect(jsonPath("$[1].botUserId").value(bot.toString()))
                .andExpect(jsonPath("$[1].botUsername").value(s.bot().getUsername()));
        // без языка — запасной вариант
        mockMvc.perform(get("/api/chats/{c}/bot-commands", s.chatId()).header("Authorization", bearer(s.alice())))
                .andExpect(jsonPath("$[1].description").value("Start"));
        // не участник — 403
        Auth stranger = register("st" + sfx());
        mockMvc.perform(get("/api/chats/{c}/bot-commands", s.chatId()).header("Authorization", bearer(stranger)))
                .andExpect(status().isForbidden());
    }

    @Test
    void featuresHaveBots() throws Exception {
        mockMvc.perform(get("/api/features")).andExpect(status().isOk()).andExpect(jsonPath("$.bots").value(true));
    }
}
