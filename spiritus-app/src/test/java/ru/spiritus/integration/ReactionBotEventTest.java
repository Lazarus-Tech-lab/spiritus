package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.ReactionService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #749: bot.update.message_reaction — DIRECT с ботом, группа (админ / не админ), канал, реакция самого бота. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReactionBotEventTest {

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        Recorder recordingReactionPublisher() { return new Recorder(); }
    }

    static class Recorder implements BotUpdatePublisher {
        final List<ReactionUpdate> reactions = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) { }
        @Override public void publishMessageReaction(ReactionUpdate update) { reactions.add(update); }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired Recorder rec;
    @Autowired ReactionService reactionService;

    @BeforeEach
    void reset() { rec.reactions.clear(); }

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "rb" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "rb" + sfx() + "bot", "React Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "bot");
        bot.setCanJoinGroups(true);
        bots.save(bot);
        return u;
    }

    private String createChat(Auth who, String type, String... others) throws Exception {
        ObjectNode n = om.createObjectNode().put("type", type);
        if (!"DIRECT".equals(type)) n.put("title", "t" + sfx());
        var arr = n.putArray("participantIds");
        for (String o : others) arr.add(o);
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated())).get("id").asText();
    }

    private void addBot(Auth owner, String chat, User bot, String role) throws Exception {
        ObjectNode n = om.createObjectNode().put("userId", bot.getId().toString());
        if (role != null) n.put("role", role);
        mockMvc.perform(post("/api/chats/" + chat + "/participants").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isOk());
    }

    private JsonNode say(Auth who, String chat, String body) throws Exception {
        return json(mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(om.createObjectNode().put("body", body).toString()))
                .andExpect(status().isCreated()));
    }

    private void react(Auth who, String chat, JsonNode msg, String emoji) {
        reactionService.react(UUID.fromString(who.userId()), UUID.fromString(chat), UUID.fromString(msg.get("id").asText()), emoji);
    }

    @Test
    void directReactionChangeAndRemoveReachBot() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = createChat(alice, "DIRECT", bot.getId().toString());
        JsonNode msg = say(alice, chat, "hi");

        react(alice, chat, msg, "👍");
        react(alice, chat, msg, "👍"); // повтор — без события
        react(alice, chat, msg, "❤️");
        reactionService.unreact(UUID.fromString(alice.userId()), UUID.fromString(chat), UUID.fromString(msg.get("id").asText()));

        assertEquals(3, rec.reactions.size());
        var first = rec.reactions.get(0);
        assertEquals(bot.getId(), first.botUserId());
        assertEquals("DIRECT", first.chatType());
        assertEquals(alice.userId(), first.userId().toString());
        assertNull(first.oldEmoji());
        assertEquals("👍", first.newEmoji());
        assertTrue(first.chatSeq() > 0);
        assertEquals("👍", rec.reactions.get(1).oldEmoji());
        assertEquals("❤️", rec.reactions.get(1).newEmoji());
        assertEquals("❤️", rec.reactions.get(2).oldEmoji());
        assertNull(rec.reactions.get(2).newEmoji());
    }

    @Test
    void groupOnlyAdminBotGetsReaction() throws Exception {
        Auth owner = register();
        Auth member = register();
        User admin = newBot();
        User plain = newBot();
        String chat = createChat(owner, "GROUP", member.userId());
        addBot(owner, chat, admin, null);
        addBot(owner, chat, plain, null);
        mockMvc.perform(patch("/api/chats/" + chat + "/participants/" + admin.getId()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"OWNER\"}")).andExpect(status().isOk());
        JsonNode msg = say(owner, chat, "hello");

        react(member, chat, msg, "🔥");

        assertEquals(1, rec.reactions.size());
        assertEquals(admin.getId(), rec.reactions.get(0).botUserId());
        assertEquals("GROUP", rec.reactions.get(0).chatType());
    }

    @Test
    void channelAndBotOwnReactionsAreNotDelivered() throws Exception {
        Auth owner = register();
        Auth sub = register();
        User bot = newBot();
        String channel = createChat(owner, "CHANNEL", sub.userId());
        addBot(owner, channel, bot, "ADMIN");
        JsonNode post = say(owner, channel, "post");
        react(sub, channel, post, "👍");
        assertTrue(rec.reactions.isEmpty());

        String chat = createChat(owner, "DIRECT", bot.getId().toString());
        JsonNode msg = say(owner, chat, "hi");
        reactionService.react(bot.getId(), UUID.fromString(chat), UUID.fromString(msg.get("id").asText()), "👍");
        assertTrue(rec.reactions.isEmpty());
    }
}
