package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #698: бот в группе и канале — добавление, my_chat_member, privacy mode, channel_post, участники (internal API). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class ChatMemberBotEventTest {
    static final String SECRET = "test-internal-secret";

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        Recorder recordingGroupPublisher() { return new Recorder(); }
    }

    static class Recorder implements BotUpdatePublisher {
        final List<MessageUpdate> messages = new CopyOnWriteArrayList<>();
        final List<MessageUpdate> posts = new CopyOnWriteArrayList<>();
        final List<ChatMemberUpdate> members = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) { messages.add(update); }
        @Override public void publishChannelPost(MessageUpdate update) { posts.add(update); }
        @Override public void publishMyChatMember(ChatMemberUpdate update) { members.add(update); }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired Recorder rec;
    @Autowired ChatService chatService;
    @Autowired MessageService messageService;

    @BeforeEach
    void reset() { rec.messages.clear(); rec.posts.clear(); rec.members.clear(); }

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "gb" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot(boolean privacy, boolean canJoin) {
        User u = users.save(User.createOfKind(UserKind.BOT, "gb" + sfx() + "bot", "Grp Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "bot");
        bot.setPrivacyMode(privacy);
        bot.setCanJoinGroups(canJoin);
        bots.save(bot);
        return u;
    }

    private String createChat(Auth who, String type) throws Exception {
        ObjectNode n = om.createObjectNode().put("type", type).put("title", "t" + sfx());
        n.putArray("participantIds").add(register().userId());
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated())).get("id").asText();
    }

    private ResultActions addMember(Auth who, String chat, User bot, String role) throws Exception {
        ObjectNode n = om.createObjectNode().put("userId", bot.getId().toString());
        if (role != null) n.put("role", role);
        return mockMvc.perform(post("/api/chats/" + chat + "/participants").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString()));
    }

    private JsonNode say(Auth who, String chat, String body, String replyTo) throws Exception {
        ObjectNode n = om.createObjectNode().put("body", body);
        if (replyTo != null) n.put("replyToMessageId", replyTo);
        return json(mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated()));
    }

    private ResultActions internal(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    @Test
    void botWithoutJoinGroupsIsRejected() throws Exception {
        Auth owner = register();
        User bot = newBot(true, false);
        String chat = createChat(owner, "GROUP");
        addMember(owner, chat, bot, null).andExpect(status().isForbidden());
        assertTrue(rec.members.isEmpty());
    }

    @Test
    void botInInitialParticipantsFollowsSameRules() throws Exception {
        Auth owner = register();
        User closed = newBot(true, false);
        User open = newBot(true, true);
        for (String type : new String[]{"GROUP", "CHANNEL"}) {
            ObjectNode n = om.createObjectNode().put("type", type).put("title", "t" + sfx());
            n.putArray("participantIds").add(register().userId()).add(closed.getId().toString());
            mockMvc.perform(post("/api/chats").header("Authorization", owner.bearer())
                    .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isForbidden());
        }
        assertTrue(rec.members.isEmpty());
        ObjectNode n = om.createObjectNode().put("type", "GROUP").put("title", "ok");
        n.putArray("participantIds").add(register().userId()).add(open.getId().toString());
        mockMvc.perform(post("/api/chats").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated());
        assertEquals(1, rec.members.size());
        assertEquals(open.getId(), rec.members.get(0).botUserId());
        assertEquals("member", rec.members.get(0).newStatus());
    }

    @Test
    void botJoinsGroupImmediatelyAndGetsMyChatMember() throws Exception {
        Auth owner = register();
        User bot = newBot(true, true);
        String chat = createChat(owner, "GROUP");
        JsonNode view = json(addMember(owner, chat, bot, null).andExpect(status().isOk()));
        boolean present = false;
        for (JsonNode p : view.get("participants")) present |= p.get("userId").asText().equals(bot.getId().toString());
        assertTrue(present, "бот добавлен без карточки-приглашения");
        assertEquals(1, rec.members.size());
        var m = rec.members.get(0);
        assertEquals(bot.getId(), m.botUserId());
        assertEquals("left", m.oldStatus());
        assertEquals("member", m.newStatus());
        assertEquals(owner.userId(), m.fromUserId().toString());

        // удаление владельцем -> kicked
        mockMvc.perform(delete("/api/chats/" + chat + "/participants/" + bot.getId()).header("Authorization", owner.bearer()))
                .andExpect(status().is2xxSuccessful());
        assertEquals("kicked", rec.members.get(1).newStatus());
        assertEquals("member", rec.members.get(1).oldStatus());
    }

    @Test
    void botLeavingAndRoleChangeAreReported() throws Exception {
        Auth owner = register();
        User bot = newBot(true, true);
        String chat = createChat(owner, "CHANNEL");
        addMember(owner, chat, bot, "SUBSCRIBER").andExpect(status().isOk());
        mockMvc.perform(patch("/api/chats/" + chat + "/participants/" + bot.getId()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isOk());
        assertEquals("member", rec.members.get(1).oldStatus());
        assertEquals("administrator", rec.members.get(1).newStatus());
        chatService.leaveChat(bot.getId(), UUID.fromString(chat));
        assertEquals("administrator", rec.members.get(2).oldStatus());
        assertEquals("left", rec.members.get(2).newStatus());
    }

    @Test
    void groupPrivacyModeFiltersMessages() throws Exception {
        Auth owner = register();
        User bot = newBot(true, true);
        String name = bot.getUsername();
        String chat = createChat(owner, "GROUP");
        addMember(owner, chat, bot, null).andExpect(status().isOk());

        say(owner, chat, "обычный разговор", null);
        say(owner, chat, "/cmd@otherbot", null);
        assertTrue(rec.messages.isEmpty(), "privacy ON: лишнее не приходит");

        say(owner, chat, "/cmd", null);
        say(owner, chat, "/cmd@" + name + " x", null);
        say(owner, chat, "эй @" + name + " привет", null);
        assertEquals(3, rec.messages.size());
        var first = rec.messages.get(0);
        assertEquals("GROUP", first.chatType());
        assertEquals(bot.getId(), first.botUserId());
        assertEquals("/cmd", first.text());

        // ответ на сообщение бота
        JsonNode botMsg = json(internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "hi")).andExpect(status().isCreated()));
        rec.messages.clear();
        say(owner, chat, "ответ без тегов", botMsg.get("messageId").asText());
        assertEquals(1, rec.messages.size());
        assertEquals(bot.getId(), rec.messages.get(0).replyToSenderId());
    }

    @Test
    void privacyOffAndGroupAdminReceiveEverythingButNotOwnMessages() throws Exception {
        Auth owner = register();
        User open = newBot(false, true);
        String chat = createChat(owner, "GROUP");
        addMember(owner, chat, open, null).andExpect(status().isOk());
        say(owner, chat, "болтовня", null);
        assertEquals(1, rec.messages.size());

        rec.messages.clear();
        internal(post("/internal/bots/" + open.getId() + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "я сам")).andExpect(status().isCreated());
        assertTrue(rec.messages.isEmpty(), "свои сообщения бот не получает");

        User strict = newBot(true, true);
        String chat2 = createChat(owner, "GROUP");
        addMember(owner, chat2, strict, null).andExpect(status().isOk());
        mockMvc.perform(patch("/api/chats/" + chat2 + "/participants/" + strict.getId()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OWNER\"}")).andExpect(status().isOk());
        rec.messages.clear();
        say(owner, chat2, "просто текст", null);
        assertEquals(1, rec.messages.size(), "бот-админ группы получает всё");
    }

    @Test
    void channelPostGoesToBotAndPublishingRightsStay() throws Exception {
        Auth owner = register();
        User bot = newBot(true, true);
        String channel = createChat(owner, "CHANNEL");
        addMember(owner, channel, bot, "SUBSCRIBER").andExpect(status().isOk());

        say(owner, channel, "новость", null);
        assertEquals(1, rec.posts.size());
        assertEquals("CHANNEL", rec.posts.get(0).chatType());
        assertTrue(rec.messages.isEmpty());

        internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", channel).put("text", "post")).andExpect(status().isForbidden());

        mockMvc.perform(patch("/api/chats/" + channel + "/participants/" + bot.getId()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isOk());
        internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", channel).put("text", "post")).andExpect(status().isCreated());
        assertEquals(1, rec.posts.size(), "пост самого бота ему не приходит");
    }

    @Test
    void chatMemberEndpoints() throws Exception {
        Auth owner = register();
        Auth other = register();
        User bot = newBot(true, true);
        String chat = createChat(owner, "GROUP");
        addMember(owner, chat, bot, null).andExpect(status().isOk());
        String base = "/internal/bots/" + bot.getId() + "/chats/" + chat;

        assertEquals("creator", json(internal(get(base + "/members/" + owner.userId()), null).andExpect(status().isOk())).get("status").asText());
        assertEquals("member", json(internal(get(base + "/members/" + bot.getId()), null)).get("status").asText());
        assertEquals("left", json(internal(get(base + "/members/" + other.userId()), null)).get("status").asText());
        assertEquals(3, json(internal(get(base + "/member-count"), null)).get("count").asInt());
        ArrayNode admins = (ArrayNode) json(internal(get(base + "/admins"), null));
        assertEquals(1, admins.size());
        assertEquals("creator", admins.get(0).get("status").asText());

        // бот не участник -> 404
        User stranger = newBot(true, true);
        internal(get("/internal/bots/" + stranger.getId() + "/chats/" + chat + "/member-count"), null)
                .andExpect(status().isNotFound());
    }
}
