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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.ChatBanRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.ChatBan;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #748: модерация через internal API бота (ban/unban/pin), chat_member и edited_* обновления. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotModerationTest {
    static final String SECRET = "test-internal-secret";

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        Rec moderationRecorder() { return new Rec(); }
    }

    static class Rec implements BotUpdatePublisher {
        final List<ChatMemberUpdate> members = new CopyOnWriteArrayList<>();
        final List<ChatMemberUpdate> chatMembers = new CopyOnWriteArrayList<>();
        final List<MessageUpdate> edited = new CopyOnWriteArrayList<>();
        final List<MessageUpdate> editedPosts = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) { }
        @Override public void publishMyChatMember(ChatMemberUpdate update) { members.add(update); }
        @Override public void publishChatMember(ChatMemberUpdate update) { chatMembers.add(update); }
        @Override public void publishEditedMessage(MessageUpdate update) { edited.add(update); }
        @Override public void publishEditedChannelPost(MessageUpdate update) { editedPosts.add(update); }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired ChatBanRepository bans;
    @Autowired Rec rec;

    @BeforeEach
    void reset() { rec.members.clear(); rec.chatMembers.clear(); rec.edited.clear(); rec.editedPosts.clear(); }

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "md" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "md" + sfx() + "bot", "Mod Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "bot");
        bot.setPrivacyMode(false);
        bot.setCanJoinGroups(true);
        bots.save(bot);
        return u;
    }

    private String createChat(Auth who, String type, Auth... members) throws Exception {
        ObjectNode n = om.createObjectNode().put("type", type).put("title", "t" + sfx());
        var ids = n.putArray("participantIds");
        for (Auth m : members) ids.add(m.userId());
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated())).get("id").asText();
    }

    private void addBot(Auth owner, String chat, User bot, String role) throws Exception {
        ObjectNode n = om.createObjectNode().put("userId", bot.getId().toString());
        if (role != null) n.put("role", role);
        mockMvc.perform(post("/api/chats/" + chat + "/participants").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isOk());
    }

    private void setRole(Auth owner, String chat, UUID user, String role) throws Exception {
        mockMvc.perform(patch("/api/chats/" + chat + "/participants/" + user).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + role + "\"}")).andExpect(status().isOk());
    }

    private ResultActions internal(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    private String inviteToken(Auth owner, String chat) throws Exception {
        return json(mockMvc.perform(post("/api/chats/" + chat + "/invite-links").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isCreated())).get("token").asText();
    }

    private ResultActions join(Auth who, String token) throws Exception {
        return mockMvc.perform(post("/api/invite-links/" + token + "/join").header("Authorization", who.bearer()));
    }

    private boolean isParticipant(Auth viewer, String chat, String userId) throws Exception {
        JsonNode view = json(mockMvc.perform(get("/api/chats/" + chat).header("Authorization", viewer.bearer()))
                .andExpect(status().isOk()));
        for (JsonNode p : view.get("participants")) if (p.get("userId").asText().equals(userId)) return true;
        return false;
    }

    private String base(User bot, String chat) { return "/internal/bots/" + bot.getId() + "/chats/" + chat; }

    private ObjectNode banBody(String userId) { return om.createObjectNode().put("userId", userId); }

    @Test
    void banRemovesMemberAndBlocksRejoinByLink() throws Exception {
        Auth owner = register();
        Auth victim = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", victim);
        addBot(owner, chat, bot, null);
        setRole(owner, chat, bot.getId(), "OWNER");
        String token = inviteToken(owner, chat);
        rec.chatMembers.clear();

        internal(post(base(bot, chat) + "/bans"), banBody(victim.userId())).andExpect(status().isNoContent());
        assertFalse(isParticipant(owner, chat, victim.userId()));
        assertTrue(bans.find(UUID.fromString(chat), UUID.fromString(victim.userId())).isPresent());
        assertEquals(1, rec.chatMembers.size());
        var cm = rec.chatMembers.get(0);
        assertEquals(bot.getId(), cm.botUserId());
        assertEquals(UUID.fromString(victim.userId()), cm.userId());
        assertEquals("member", cm.oldStatus());
        assertEquals("kicked", cm.newStatus());

        join(victim, token).andExpect(status().isForbidden());
        // адресное приглашение владельца тоже не пускает
        mockMvc.perform(post("/api/chats/" + chat + "/participants").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("userId", victim.userId()).toString())).andExpect(status().isForbidden());

        // unban (only_if_banned) снимает бан, вход снова возможен
        rec.chatMembers.clear();
        internal(delete(base(bot, chat) + "/bans/" + victim.userId() + "?onlyIfBanned=true"), null)
                .andExpect(status().isNoContent());
        assertEquals("kicked", rec.chatMembers.get(0).oldStatus());
        assertEquals("left", rec.chatMembers.get(0).newStatus());
        join(victim, token).andExpect(status().isOk());
        assertTrue(isParticipant(owner, chat, victim.userId()));
        assertEquals("member", rec.chatMembers.get(rec.chatMembers.size() - 1).newStatus());
    }

    @Test
    void temporaryBanExpiresAndPermanentForLongOrShortDates() throws Exception {
        Auth owner = register();
        Auth victim = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", victim);
        addBot(owner, chat, bot, null);
        setRole(owner, chat, bot.getId(), "OWNER");
        String token = inviteToken(owner, chat);

        // дата в прошлом (короче 30 с) — бан навсегда, как в Telegram
        internal(post(base(bot, chat) + "/bans"),
                banBody(victim.userId()).put("untilDate", Instant.now().minusSeconds(5).toString()))
                .andExpect(status().isNoContent());
        assertNull(bans.find(UUID.fromString(chat), UUID.fromString(victim.userId())).orElseThrow().untilDate());
        join(victim, token).andExpect(status().isForbidden());

        // истёкший бан в БД не мешает (и снимается)
        bans.save(new ChatBan(UUID.fromString(chat), UUID.fromString(victim.userId()), bot.getId(),
                Instant.now().minusSeconds(60), Instant.now().minusSeconds(3600)));
        join(victim, token).andExpect(status().isOk());
        assertTrue(bans.find(UUID.fromString(chat), UUID.fromString(victim.userId())).isEmpty());

        // срок через час — сохраняется
        Instant until = Instant.now().plusSeconds(3600);
        internal(post(base(bot, chat) + "/bans"), banBody(victim.userId()).put("untilDate", until.toString()))
                .andExpect(status().isNoContent());
        assertNotNull(bans.find(UUID.fromString(chat), UUID.fromString(victim.userId())).orElseThrow().untilDate());
    }

    private static void assertNull(Object o) { org.junit.jupiter.api.Assertions.assertNull(o); }

    @Test
    void banRules() throws Exception {
        Auth owner = register();
        Auth member = register();
        User bot = newBot();
        String group = createChat(owner, "GROUP", member);
        addBot(owner, group, bot, null);

        // бот не админ — 403
        internal(post(base(bot, group) + "/bans"), banBody(member.userId())).andExpect(status().isForbidden());
        setRole(owner, group, bot.getId(), "OWNER");

        // владелец чата — 400, неизвестный пользователь — 404
        internal(post(base(bot, group) + "/bans"), banBody(owner.userId())).andExpect(status().isBadRequest());
        internal(post(base(bot, group) + "/bans"), banBody(UUID.randomUUID().toString())).andExpect(status().isNotFound());
        internal(post(base(bot, group) + "/bans"), om.createObjectNode()).andExpect(status().isBadRequest());

        // DIRECT — 400/404, чужой бот (не участник) — 404
        String direct = json(mockMvc.perform(post("/api/chats").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("type", "DIRECT").set("participantIds",
                        om.createArrayNode().add(member.userId())).toString())).andExpect(status().isCreated())).get("id").asText();
        internal(post(base(bot, direct) + "/bans"), banBody(member.userId())).andExpect(status().is4xxClientError());
        User stranger = newBot();
        internal(post(base(stranger, group) + "/bans"), banBody(member.userId())).andExpect(status().isNotFound());
    }

    @Test
    void unbanWithoutOnlyIfBannedRemovesMember() throws Exception {
        Auth owner = register();
        Auth member = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", member);
        addBot(owner, chat, bot, null);
        setRole(owner, chat, bot.getId(), "OWNER");

        internal(delete(base(bot, chat) + "/bans/" + member.userId() + "?onlyIfBanned=true"), null)
                .andExpect(status().isNoContent());
        assertTrue(isParticipant(owner, chat, member.userId()), "only_if_banned не трогает участника");

        rec.chatMembers.clear();
        internal(delete(base(bot, chat) + "/bans/" + member.userId()), null).andExpect(status().isNoContent());
        assertFalse(isParticipant(owner, chat, member.userId()));
        assertEquals("left", rec.chatMembers.get(0).newStatus());
        assertTrue(bans.find(UUID.fromString(chat), UUID.fromString(member.userId())).isEmpty());
    }

    @Test
    void pinAndUnpin() throws Exception {
        Auth owner = register();
        Auth member = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", member);
        addBot(owner, chat, bot, null);

        JsonNode m1 = json(internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "один")).andExpect(status().isCreated()));
        JsonNode m2 = json(internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "два")).andExpect(status().isCreated()));

        // не админ группы — 403
        internal(put(base(bot, chat) + "/pin"), om.createObjectNode().put("chatSeq", m1.get("chatSeq").asLong()))
                .andExpect(status().isForbidden());
        setRole(owner, chat, bot.getId(), "OWNER");

        internal(put(base(bot, chat) + "/pin"), om.createObjectNode().put("chatSeq", 9999)).andExpect(status().isNotFound());
        internal(put(base(bot, chat) + "/pin"), om.createObjectNode().put("chatSeq", m1.get("chatSeq").asLong()))
                .andExpect(status().isNoContent());
        assertEquals(m1.get("messageId").asText(), pinnedId(owner, chat));

        // снять «чужое» закреплённое — no-op
        internal(delete(base(bot, chat) + "/pin?chatSeq=" + m2.get("chatSeq").asLong()), null).andExpect(status().isNoContent());
        assertEquals(m1.get("messageId").asText(), pinnedId(owner, chat));

        internal(delete(base(bot, chat) + "/pin?chatSeq=" + m1.get("chatSeq").asLong()), null).andExpect(status().isNoContent());
        assertEquals("", pinnedId(owner, chat));

        // без chatSeq снимает текущее
        internal(put(base(bot, chat) + "/pin"), om.createObjectNode().put("chatSeq", m2.get("chatSeq").asLong()))
                .andExpect(status().isNoContent());
        internal(delete(base(bot, chat) + "/pin"), null).andExpect(status().isNoContent());
        assertEquals("", pinnedId(owner, chat));
    }

    private String pinnedId(Auth viewer, String chat) throws Exception {
        JsonNode view = json(mockMvc.perform(get("/api/chats/" + chat).header("Authorization", viewer.bearer()))
                .andExpect(status().isOk()));
        JsonNode pinned = view.get("pinnedMessage");
        return pinned == null || pinned.isNull() ? "" : pinned.get("id").asText();
    }

    @Test
    void humanEditGoesToAdminBotAsEditedMessageButNotOwnEdit() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", register());
        addBot(owner, chat, bot, null);

        JsonNode sent = json(mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"привет\"}")).andExpect(status().isCreated()));
        mockMvc.perform(patch("/api/chats/" + chat + "/messages/" + sent.get("id").asText()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"привет!\"}")).andExpect(status().isOk());
        assertEquals(1, rec.edited.size());
        var e = rec.edited.get(0);
        assertEquals("привет!", e.text());
        assertEquals(bot.getId(), e.botUserId());
        assertNotNull(e.editedAt());
        assertEquals("GROUP", e.chatType());
        assertTrue(rec.editedPosts.isEmpty());

        // правка самого бота ему не приходит
        JsonNode own = json(internal(post("/internal/bots/" + bot.getId() + "/messages"),
                om.createObjectNode().put("chatId", chat).put("text", "я")).andExpect(status().isCreated()));
        rec.edited.clear();
        internal(patch("/internal/bots/" + bot.getId() + "/messages/" + own.get("messageId").asText()),
                om.createObjectNode().put("chatId", chat).put("text", "я!")).andExpect(status().isOk());
        assertTrue(rec.edited.isEmpty());
    }

    @Test
    void channelEditGoesAsEditedChannelPost() throws Exception {
        Auth owner = register();
        User bot = newBot();
        String chat = createChat(owner, "CHANNEL");
        addBot(owner, chat, bot, "SUBSCRIBER");
        JsonNode sent = json(mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"новость\"}")).andExpect(status().isCreated()));
        mockMvc.perform(patch("/api/chats/" + chat + "/messages/" + sent.get("id").asText()).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"новость 2\"}")).andExpect(status().isOk());
        assertEquals(1, rec.editedPosts.size());
        assertEquals("CHANNEL", rec.editedPosts.get(0).chatType());
        assertNotNull(rec.editedPosts.get(0).editedAt());
        assertTrue(rec.edited.isEmpty());
    }

    @Test
    void chatMemberGoesToAdminBotsOnlyOnJoinLeaveAndRole() throws Exception {
        Auth owner = register();
        Auth guest = register();
        User admin = newBot();
        User plain = newBot();
        String chat = createChat(owner, "GROUP", register());
        addBot(owner, chat, admin, null);
        addBot(owner, chat, plain, null);
        setRole(owner, chat, admin.getId(), "OWNER");
        rec.chatMembers.clear();

        join(guest, inviteToken(owner, chat)).andExpect(status().isOk());
        assertEquals(1, rec.chatMembers.size(), "только бот-админ");
        assertEquals(admin.getId(), rec.chatMembers.get(0).botUserId());
        assertEquals("left", rec.chatMembers.get(0).oldStatus());
        assertEquals("member", rec.chatMembers.get(0).newStatus());

        mockMvc.perform(post("/api/chats/" + chat + "/leave").header("Authorization", guest.bearer()))
                .andExpect(status().is2xxSuccessful());
        assertEquals("left", rec.chatMembers.get(1).newStatus());
    }
}
