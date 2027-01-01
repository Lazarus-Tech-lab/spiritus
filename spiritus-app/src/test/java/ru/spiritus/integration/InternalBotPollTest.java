package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #749: sendPoll / stopPoll / setMessageReaction бота через внутренний API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotPollTest {
    static final String SECRET = "test-internal-secret";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired ru.spiritus.application.port.out.MessageReactionRepository reactions;

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "bp" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "bp" + sfx() + "bot", "Poll Bot", "hash"));
        bots.save(Bot.create(u, null, null, "bot"));
        return u;
    }

    private ResultActions internal(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    /** DIRECT человек-бот, в котором человек уже написал (бот не начинает диалог). */
    private String chatWith(Auth alice, User bot) throws Exception {
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("type", "DIRECT")
                        .set("participantIds", om.createArrayNode().add(bot.getId().toString())).toString()))
                .andExpect(status().isCreated())).get("id").asText();
        mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(om.createObjectNode().put("body", "hi").toString()))
                .andExpect(status().isCreated());
        return chat;
    }

    private ObjectNode pollBody(String chat, int options) {
        ObjectNode n = om.createObjectNode().put("chatId", chat).put("question", "Кто?").put("anonymous", true);
        var arr = n.putArray("options");
        for (int i = 0; i < options; i++) arr.add("o" + i);
        return n;
    }

    @Test
    void sendAndStopPoll() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWith(alice, bot);
        String base = "/internal/bots/" + bot.getId();

        JsonNode sent = json(internal(post(base + "/polls"), pollBody(chat, 3)).andExpect(status().isCreated()));
        assertEquals(chat, sent.get("chatId").asText());
        assertTrue(sent.get("chatSeq").asLong() > 0);
        JsonNode poll = sent.get("poll");
        assertEquals("Кто?", poll.get("question").asText());
        assertEquals(3, poll.get("options").size());
        assertEquals(0, poll.get("voters").asLong());
        assertFalse(poll.get("closed").asBoolean());
        assertTrue(poll.get("anonymous").asBoolean());

        String msg = sent.get("messageId").asText();
        JsonNode stopped = json(internal(post(base + "/messages/" + msg + "/poll/close?chatId=" + chat), null)
                .andExpect(status().isOk()));
        assertTrue(stopped.get("closed").asBoolean());
    }

    @Test
    void invalidOptionCountIsRejected() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWith(alice, bot);
        String base = "/internal/bots/" + bot.getId();
        internal(post(base + "/polls"), pollBody(chat, 1)).andExpect(status().isBadRequest());
        internal(post(base + "/polls"), pollBody(chat, 13)).andExpect(status().isBadRequest());
    }

    @Test
    void cannotStopPlainMessage() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWith(alice, bot);
        String base = "/internal/bots/" + bot.getId();
        JsonNode plain = json(internal(post(base + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "plain")).andExpect(status().isCreated()));
        internal(post(base + "/messages/" + plain.get("messageId").asText() + "/poll/close?chatId=" + chat), null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void botReactionSetAndRemove() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWith(alice, bot);
        String base = "/internal/bots/" + bot.getId();
        JsonNode sent = json(internal(post(base + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "x")).andExpect(status().isCreated()));
        String msg = sent.get("messageId").asText();

        internal(put(base + "/messages/" + msg + "/reaction"), om.createObjectNode().put("chatId", chat).put("emoji", "👍"))
                .andExpect(status().isNoContent());
        UUID msgId = UUID.fromString(msg);
        var stored = reactions.find(msgId, bot.getId());
        assertTrue(stored.isPresent());
        assertEquals("👍", stored.get().getEmoji());
        internal(delete(base + "/messages/" + msg + "/reaction?chatId=" + chat), null).andExpect(status().isNoContent());
        assertTrue(reactions.find(msgId, bot.getId()).isEmpty());
    }
}
