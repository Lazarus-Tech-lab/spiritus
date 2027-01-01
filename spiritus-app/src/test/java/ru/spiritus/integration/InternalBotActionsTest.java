package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserBlockPolicy;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #696: /internal/bots/** — кнопки, ответ, правка, удаление, typing, команды и правила 403/404 для действий бота. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotActionsTest {
    static final String SECRET = "test-internal-secret";
    static final String KB = "{\"inline_keyboard\":[[{\"text\":\"Ok\",\"callback_data\":\"ok\"}]]}";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired ru.spiritus.application.port.out.ChatRepository chats;
    @MockitoBean UserBlockPolicy blocks;

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "ia" + sfx();
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsString(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123")))).andExpect(status().isCreated()).andReturn();
        JsonNode b = om.readTree(r.getResponse().getContentAsString());
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "ia" + sfx() + "bot", "Act Bot", "hash"));
        bots.save(Bot.create(u, null, null, "bot"));
        return u;
    }

    private String createChat(Auth who, String type, String... others) throws Exception {
        ObjectNode n = om.createObjectNode().put("type", type);
        if (!type.equals("DIRECT") && !type.equals("SECRET")) n.put("title", "g");
        ArrayNode ids = n.putArray("participantIds");
        for (String o : others) ids.add(o);
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated())).get("id").asText();
    }

    private String human(Auth who, String chat, String body) throws Exception {
        return json(mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(om.createObjectNode().put("body", body).toString())
        ).andExpect(status().isCreated())).get("id").asText();
    }

    private ResultActions raw(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    private ObjectNode sendBody(String chat, String text) {
        return om.createObjectNode().put("chatId", chat).put("text", text);
    }

    private ResultActions send(User bot, JsonNode body) throws Exception {
        return raw(post("/internal/bots/" + bot.getId() + "/messages"), body);
    }

    private ResultActions edit(User bot, String msg, String chat, String text, String markup, boolean markupOnly) throws Exception {
        ObjectNode n = om.createObjectNode().put("chatId", chat).put("markupOnly", markupOnly);
        if (text != null) n.put("text", text);
        if (markup != null) n.put("replyMarkup", markup);
        return raw(patch("/internal/bots/" + bot.getId() + "/messages/" + msg), n);
    }

    private ResultActions del(User bot, String chat, String msg) throws Exception {
        return raw(delete("/internal/bots/" + bot.getId() + "/messages/" + msg + "?chatId=" + chat), null);
    }

    private String desc(ResultActions r) throws Exception { return json(r).path("message").asText(); }

    private ObjectNode commands(String... pairs) {
        ObjectNode n = om.createObjectNode();
        ArrayNode a = n.putArray("commands");
        for (int i = 0; i < pairs.length; i += 2) a.addObject().put("command", pairs[i]).put("description", pairs[i + 1]);
        return n;
    }

    @Test
    void botCannotInitiateConversationAndRespectsBlock() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = createChat(alice, "DIRECT", bot.getId().toString());
        assertEquals("bot can't initiate conversation with a user",
                desc(send(bot, sendBody(chat, "first")).andExpect(status().isForbidden())));
        human(alice, chat, "hi");
        send(bot, sendBody(chat, "ok")).andExpect(status().isCreated());
        when(blocks.isBlocked(any(), any())).thenReturn(true);
        try {
            assertEquals("bot was blocked by the user",
                    desc(send(bot, sendBody(chat, "blocked")).andExpect(status().isForbidden())));
        } finally {
            when(blocks.isBlocked(any(), any())).thenReturn(false);
        }
    }

    @Test
    void secretChatIsNotFoundForBot() throws Exception {
        Auth alice = register();
        Auth bob = register();
        User bot = newBot();
        String secret = createChat(alice, "SECRET", bob.userId());
        send(bot, sendBody(secret, "x")).andExpect(status().isNotFound());
        raw(post("/internal/bots/" + bot.getId() + "/typing"), om.createObjectNode().put("chatId", secret))
                .andExpect(status().isNotFound());
        del(bot, secret, UUID.randomUUID().toString()).andExpect(status().isNotFound());
    }

    @Test
    void sendWithMarkupAndReply() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = createChat(alice, "DIRECT", bot.getId().toString());
        String h = human(alice, chat, "hi");
        ObjectNode body = sendBody(chat, "**bold**").put("replyMarkup", KB).put("replyToMessageId", h);
        JsonNode r = json(send(bot, body).andExpect(status().isCreated()));
        assertEquals(KB, r.get("replyMarkup").asText());
        String list = mockMvc.perform(get("/api/chats/" + chat + "/messages").header("Authorization", alice.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(list.contains("inline_keyboard"));
        assertTrue(list.contains(h));
        send(bot, sendBody(chat, "a").put("replyMarkup", "x".repeat(9000))).andExpect(status().isBadRequest());
    }

    @Test
    void editDeleteAndTyping() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = createChat(alice, "DIRECT", bot.getId().toString());
        String h = human(alice, chat, "hi");
        String id = json(send(bot, sendBody(chat, "one").put("replyMarkup", KB)).andExpect(status().isCreated()))
                .get("messageId").asText();

        // текст без replyMarkup: кнопки сняты
        JsonNode e = json(edit(bot, id, chat, "two", null, false).andExpect(status().isOk()));
        assertTrue(e.get("replyMarkup").isNull());
        assertFalse(e.get("editedAt").isNull());
        assertEquals("message is not modified", desc(edit(bot, id, chat, "two", null, false).andExpect(status().isBadRequest())));
        // только кнопки
        JsonNode e2 = json(edit(bot, id, chat, null, KB, true).andExpect(status().isOk()));
        assertEquals(KB, e2.get("replyMarkup").asText());
        edit(bot, id, chat, null, KB, true).andExpect(status().isBadRequest());
        // правка одних кнопок не ставит «изменено»
        String fresh = json(send(bot, sendBody(chat, "pages")).andExpect(status().isCreated())).get("messageId").asText();
        assertTrue(json(edit(bot, fresh, chat, null, KB, true).andExpect(status().isOk())).get("editedAt").isNull());
        // чужое сообщение
        assertEquals("message can't be edited", desc(edit(bot, h, chat, "x", null, false).andExpect(status().isBadRequest())));

        raw(post("/internal/bots/" + bot.getId() + "/typing"), om.createObjectNode().put("chatId", chat))
                .andExpect(status().isNoContent());

        // чужое в личке не удалить, своё — можно, повтор и неизвестный id — «не найдено»
        assertEquals("message can't be deleted", desc(del(bot, chat, h).andExpect(status().isBadRequest())));
        del(bot, chat, id).andExpect(status().isNoContent());
        assertEquals("message to delete not found", desc(del(bot, chat, id).andExpect(status().isBadRequest())));
        assertEquals("message to delete not found",
                desc(del(bot, chat, UUID.randomUUID().toString()).andExpect(status().isBadRequest())));
    }

    @Test
    void botAdminDeletesForeignMessageInGroup() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String group = createChat(alice, "GROUP", bot.getId().toString());
        String first = human(alice, group, "one");
        String second = human(alice, group, "two");
        del(bot, group, first).andExpect(status().isBadRequest());
        var part = chats.findParticipant(UUID.fromString(group), bot.getId()).orElseThrow();
        part.setRole(ru.spiritus.domain.ParticipantRole.ADMIN);
        chats.saveParticipant(part);
        del(bot, group, second).andExpect(status().isNoContent());
        // в группе правило «не писать первым» не действует
        send(bot, sendBody(group, "hello group")).andExpect(status().isCreated());
    }

    @Test
    void commandsByScopeAndLanguage() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = createChat(alice, "DIRECT", bot.getId().toString());
        String base = "/internal/bots/" + bot.getId() + "/commands";
        raw(put(base), commands("start", "Go", "help", "Help")).andExpect(status().isNoContent());
        raw(put(base + "?language=ru"), commands("start", "Поехали")).andExpect(status().isNoContent());
        raw(put(base + "?scope=CHAT&chatId=" + chat), commands("only_here", "Here")).andExpect(status().isNoContent());
        assertEquals(2, json(raw(get(base), null).andExpect(status().isOk())).size());
        assertEquals(1, json(raw(get(base + "?language=ru"), null).andExpect(status().isOk())).size());
        assertEquals("only_here", json(raw(get(base + "?scope=CHAT&chatId=" + chat), null)).get(0).get("command").asText());

        // команды видны в «/» чата
        String visible = mockMvc.perform(get("/api/chats/" + chat + "/bot-commands").header("Authorization", alice.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(visible.contains("only_here"));
        assertTrue(visible.contains("help"));

        // замена одной области не трогает остальные
        raw(put(base), commands("new", "N")).andExpect(status().isNoContent());
        assertEquals(1, json(raw(get(base), null)).size());
        assertEquals(1, json(raw(get(base + "?language=ru"), null)).size());
        raw(delete(base + "?language=ru"), null).andExpect(status().isNoContent());
        assertEquals(0, json(raw(get(base + "?language=ru"), null)).size());

        // валидация
        raw(put(base), commands("Bad-Name", "x")).andExpect(status().isBadRequest());
        String[] many = new String[202];
        for (int i = 0; i < 101; i++) { many[2 * i] = "c" + i; many[2 * i + 1] = "d"; }
        raw(put(base), commands(many)).andExpect(status().isBadRequest());
        raw(put(base + "?scope=CHAT"), commands()).andExpect(status().isBadRequest());
    }

    // ---- #735: forward / copy / profile ----

    private String messages(Auth who, String chat) throws Exception {
        return mockMvc.perform(get("/api/chats/" + chat + "/messages").header("Authorization", who.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private ObjectNode transfer(String to, String from, String msg) {
        return om.createObjectNode().put("chatId", to).put("fromChatId", from).put("messageId", msg);
    }

    @Test
    void forwardAndCopyByBot() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String group = createChat(alice, "GROUP", bot.getId().toString());
        String direct = createChat(alice, "DIRECT", bot.getId().toString());
        human(alice, direct, "hi");
        String src = human(alice, group, "original text");

        JsonNode fwd = json(raw(post("/internal/bots/" + bot.getId() + "/messages/forward"), transfer(direct, group, src))
                .andExpect(status().isCreated()));
        assertTrue(fwd.get("chatSeq").asLong() > 0);
        String list = messages(alice, direct);
        assertTrue(list.contains("original text"));
        assertTrue(list.contains(src), "у пересланного есть ссылка на источник");

        ObjectNode copyBody = transfer(direct, group, src).put("replaceCaption", true).put("caption", "new caption")
                .put("replyMarkup", KB);
        JsonNode copy = json(raw(post("/internal/bots/" + bot.getId() + "/messages/copy"), copyBody).andExpect(status().isCreated()));
        assertTrue(copy.get("chatSeq").asLong() > fwd.get("chatSeq").asLong());
        JsonNode items = om.readTree(messages(alice, direct));
        JsonNode arr = items.isArray() ? items : items.path("items");
        JsonNode last = arr.get(arr.size() - 1);
        String after = last.toString();
        assertTrue(after.contains("new caption") && after.contains("inline_keyboard"), after);
        assertFalse(after.contains(src), "у копии нет шапки «переслано»");

        // без replaceCaption — исходный текст
        raw(post("/internal/bots/" + bot.getId() + "/messages/copy"), transfer(direct, group, src)).andExpect(status().isCreated());
        assertTrue(messages(alice, direct).split("original text", -1).length >= 3);
    }

    @Test
    void forwardAndCopyAccessRules() throws Exception {
        Auth alice = register();
        Auth bob = register();
        User bot = newBot();
        String direct = createChat(alice, "DIRECT", bot.getId().toString());
        human(alice, direct, "hi");
        String foreign = createChat(alice, "GROUP", bob.userId());
        String foreignMsg = human(alice, foreign, "private talk");
        String secret = createChat(alice, "SECRET", bob.userId());
        String path = "/internal/bots/" + bot.getId() + "/messages/";
        // бот не участник исходного чата
        for (String m : new String[]{"forward", "copy"}) {
            raw(post(path + m), transfer(direct, foreign, foreignMsg)).andExpect(status().isForbidden());
            // SECRET — как несуществующий
            raw(post(path + m), transfer(direct, secret, UUID.randomUUID().toString())).andExpect(status().isNotFound());
            raw(post(path + m), transfer(secret, direct, UUID.randomUUID().toString())).andExpect(status().isNotFound());
        }
        // бот не участник целевого чата
        String own = human(alice, direct, "mine");
        raw(post(path + "copy"), transfer(foreign, direct, own)).andExpect(status().isForbidden());
    }

    @Test
    void profileNameAndDescriptions() throws Exception {
        User bot = newBot();
        String base = "/internal/bots/" + bot.getId() + "/profile";
        JsonNode p = json(raw(get(base), null).andExpect(status().isOk()));
        assertEquals("Act Bot", p.get("name").asText());
        raw(put(base), om.createObjectNode().put("name", "Renamed").put("description", "Long text").put("shortDescription", "Short"))
                .andExpect(status().isOk());
        p = json(raw(get(base), null));
        assertEquals("Renamed", p.get("name").asText());
        assertEquals("Long text", p.get("description").asText());
        assertEquals("Short", p.get("shortDescription").asText());
        assertEquals("Renamed", users.findById(bot.getId()).orElseThrow().getDisplayName());
        assertEquals("Long text", bots.findByUserId(bot.getId()).orElseThrow().getDescription());
        assertEquals("Short", bots.findByUserId(bot.getId()).orElseThrow().getAbout());
        // null — не менять, пустая строка — очистить
        raw(put(base), om.createObjectNode().put("description", "")).andExpect(status().isOk());
        p = json(raw(get(base), null));
        assertEquals("Renamed", p.get("name").asText());
        assertEquals("", p.get("description").asText());
        assertEquals("Short", p.get("shortDescription").asText());
        // валидация
        raw(put(base), om.createObjectNode().put("name", " ")).andExpect(status().isBadRequest());
        raw(put(base), om.createObjectNode().put("name", "n".repeat(65))).andExpect(status().isBadRequest());
        raw(put(base), om.createObjectNode().put("description", "d".repeat(513))).andExpect(status().isBadRequest());
        raw(put(base), om.createObjectNode().put("shortDescription", "s".repeat(121))).andExpect(status().isBadRequest());
    }
}
