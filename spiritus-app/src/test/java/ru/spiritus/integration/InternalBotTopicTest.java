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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #750: бот пишет в тему форума через внутренний API (topicId), в ответе topicThreadNum. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotTopicTest {
    static final String SECRET = "test-internal-secret";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "bt" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "bt" + sfx() + "bot", "Topic Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "bot");
        bot.setPrivacyMode(false);
        bot.setCanJoinGroups(true);
        bots.save(bot);
        return u;
    }

    private ResultActions internal(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    private String group(Auth owner, User bot) throws Exception {
        ObjectNode n = om.createObjectNode().put("type", "GROUP").put("title", "g" + sfx());
        n.putArray("participantIds").add(register().userId()).add(bot.getId().toString());
        return json(mockMvc.perform(post("/api/chats").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated())).get("id").asText();
    }

    private void forum(Auth owner, String chat) throws Exception {
        mockMvc.perform(patch("/api/chats/{c}/forum", chat).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}")).andExpect(status().isOk());
    }

    private String topic(Auth owner, String chat, String title) throws Exception {
        return json(mockMvc.perform(post("/api/chats/{c}/topics", chat).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isCreated())).get("id").asText();
    }

    private String general(Auth owner, String chat) throws Exception {
        JsonNode list = json(mockMvc.perform(get("/api/chats/{c}/topics", chat).header("Authorization", owner.bearer()))
                .andExpect(status().isOk()));
        for (JsonNode t : list) if (t.get("general").asBoolean()) return t.get("id").asText();
        return fail("no General");
    }

    private ObjectNode text(String chat, String topicId) {
        ObjectNode n = om.createObjectNode().put("chatId", chat).put("text", "hi");
        if (topicId != null) n.put("topicId", topicId);
        return n;
    }

    private int feedSize(Auth owner, String chat, String topicId) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages", chat).header("Authorization", owner.bearer())
                .param("topicId", topicId)).andExpect(status().isOk())).get("items").size();
    }

    @Test
    void botWritesToTopicAndGeneral() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String chat = group(owner, bot);
        forum(owner, chat);
        String t = topic(owner, chat, "Баги");
        String general = general(owner, chat);
        String base = "/internal/bots/" + bot.getId();

        JsonNode inTopic = json(internal(post(base + "/messages"), text(chat, t)).andExpect(status().isCreated()));
        assertEquals(2, inTopic.get("topicThreadNum").asLong());
        assertEquals(1, feedSize(owner, chat, t));

        JsonNode inGeneral = json(internal(post(base + "/messages"), text(chat, general)).andExpect(status().isCreated()));
        assertTrue(inGeneral.get("topicThreadNum") == null || inGeneral.get("topicThreadNum").isNull());
        assertEquals(1, feedSize(owner, chat, general));

        JsonNode plain = json(internal(post(base + "/messages"), text(chat, null)).andExpect(status().isCreated()));
        assertTrue(plain.get("topicThreadNum") == null || plain.get("topicThreadNum").isNull());
        assertEquals(1, feedSize(owner, chat, t));
    }

    @Test
    void notForumAndForeignTopicAre400() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String forumChat = group(owner, bot);
        forum(owner, forumChat);
        String t = topic(owner, forumChat, "Тема");
        String plainChat = group(owner, bot);
        String otherForum = group(owner, bot);
        forum(owner, otherForum);
        String base = "/internal/bots/" + bot.getId();

        internal(post(base + "/messages"), text(plainChat, t)).andExpect(status().isBadRequest());
        internal(post(base + "/messages"), text(otherForum, t)).andExpect(status().isBadRequest());
        internal(post(base + "/messages"), text(forumChat, UUID.randomUUID().toString())).andExpect(status().isBadRequest());
    }

    @Test
    void closedTopicIsForbiddenForBot() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String chat = group(owner, bot);
        forum(owner, chat);
        String t = topic(owner, chat, "Закрытая");
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat, t).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"closed\":true}")).andExpect(status().isOk());
        internal(post("/internal/bots/" + bot.getId() + "/messages"), text(chat, t)).andExpect(status().isForbidden());
    }

    @Test
    void pollCopyAndForwardGoToTopic() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String chat = group(owner, bot);
        forum(owner, chat);
        String t = topic(owner, chat, "Тема");
        String base = "/internal/bots/" + bot.getId();

        ObjectNode poll = om.createObjectNode().put("chatId", chat).put("question", "Q?").put("topicId", t);
        poll.putArray("options").add("a").add("b");
        JsonNode p = json(internal(post(base + "/polls"), poll).andExpect(status().isCreated()));
        assertEquals(2, p.get("topicThreadNum").asLong());
        assertEquals(1, feedSize(owner, chat, t));

        JsonNode src = json(internal(post(base + "/messages"), text(chat, null)).andExpect(status().isCreated()));
        ObjectNode copy = om.createObjectNode().put("chatId", chat).put("fromChatId", chat)
                .put("messageId", src.get("messageId").asText()).put("topicId", t);
        JsonNode c = json(internal(post(base + "/messages/copy"), copy).andExpect(status().isCreated()));
        assertEquals(2, c.get("topicThreadNum").asLong());
        JsonNode f = json(internal(post(base + "/messages/forward"), copy).andExpect(status().isCreated()));
        assertEquals(2, f.get("topicThreadNum").asLong());
        assertEquals(3, feedSize(owner, chat, t));

        // без topicId старое поведение: копия в General
        copy.remove("topicId");
        JsonNode c2 = json(internal(post(base + "/messages/copy"), copy).andExpect(status().isCreated()));
        assertTrue(c2.get("topicThreadNum") == null || c2.get("topicThreadNum").isNull());
        assertEquals(3, feedSize(owner, chat, t));
    }
}
