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
import ru.spiritus.application.port.out.ChatRestrictionRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.ChatRestriction;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #752: restrictChatMember через internal API — права, 403 при действиях, срок, chat_member, ParticipantResponse. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotRestrictTest {
    static final String SECRET = "test-internal-secret";

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        Rec restrictRecorder() { return new Rec(); }
    }

    static class Rec implements BotUpdatePublisher {
        final List<ChatMemberUpdate> chatMembers = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) { }
        @Override public void publishMyChatMember(ChatMemberUpdate update) { }
        @Override public void publishChatMember(ChatMemberUpdate update) { chatMembers.add(update); }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired ChatRestrictionRepository restrictions;
    @Autowired Rec rec;

    @BeforeEach
    void reset() { rec.chatMembers.clear(); }

    private record Auth(String bearer, String userId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private Auth register() throws Exception {
        String name = "rs" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123").toString())).andExpect(status().isCreated()));
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "rs" + sfx() + "bot", "Restrict Bot", "hash"));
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

    private void addBotAs(Auth owner, String chat, User bot, String role) throws Exception {
        mockMvc.perform(post("/api/chats/" + chat + "/participants").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content(om.createObjectNode().put("userId", bot.getId().toString()).toString())).andExpect(status().isOk());
        if (role != null) setRole(owner, chat, bot.getId().toString(), role);
    }

    private void setRole(Auth owner, String chat, String user, String role) throws Exception {
        mockMvc.perform(patch("/api/chats/" + chat + "/participants/" + user).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + role + "\"}")).andExpect(status().isOk());
    }

    private ResultActions internal(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    private String base(User bot, String chat) { return "/internal/bots/" + bot.getId() + "/chats/" + chat; }

    private ResultActions restrict(User bot, String chat, String userId, boolean msg, boolean media, boolean polls,
                                   boolean other, Instant until) throws Exception {
        ObjectNode n = om.createObjectNode().put("userId", userId).put("canSendMessages", msg).put("canSendMedia", media)
                .put("canSendPolls", polls).put("canSendOther", other);
        if (until != null) n.put("untilDate", until.toString());
        return internal(post(base(bot, chat) + "/restrictions"), n);
    }

    private ResultActions sendText(Auth who, String chat) throws Exception {
        return mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", who.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}"));
    }

    private void assertRestricted(ResultActions r) throws Exception {
        r.andExpect(status().isForbidden());
        assertTrue(r.andReturn().getResponse().getContentAsString().contains("restricted:"),
                r.andReturn().getResponse().getContentAsString());
    }

    private record Fixture(Auth owner, Auth member, User bot, String chat) {}

    private Fixture fixture() throws Exception {
        Auth owner = register();
        Auth member = register();
        User bot = newBot();
        String chat = createChat(owner, "GROUP", member);
        addBotAs(owner, chat, bot, "OWNER"); // в группе админ-роль — OWNER
        return new Fixture(owner, member, bot, chat);
    }

    @Test
    void restrictBlocksMessagesAndLiftRestores() throws Exception {
        var f = fixture();
        String first = json(sendText(f.member, f.chat).andExpect(status().isCreated())).get("id").asText();
        rec.chatMembers.clear();

        restrict(f.bot, f.chat, f.member.userId(), false, false, false, false, null).andExpect(status().isNoContent());
        assertRestricted(sendText(f.member, f.chat));
        assertEquals(1, rec.chatMembers.size());
        assertEquals("member", rec.chatMembers.get(0).oldStatus());
        assertEquals("restricted", rec.chatMembers.get(0).newStatus());

        // реакция и правка тоже запрещены, чтение и участие — нет
        assertRestricted(mockMvc.perform(put("/api/chats/" + f.chat + "/messages/" + first + "/reaction")
                .header("Authorization", f.member.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"emoji\":\"👍\"}")));
        assertRestricted(mockMvc.perform(patch("/api/chats/" + f.chat + "/messages/" + first)
                .header("Authorization", f.member.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\"}")));
        mockMvc.perform(get("/api/chats/" + f.chat + "/messages").header("Authorization", f.member.bearer()))
                .andExpect(status().isOk());

        // getChatMember и ParticipantResponse
        JsonNode m = json(internal(get(base(f.bot, f.chat) + "/members/" + f.member.userId()), null).andExpect(status().isOk()));
        assertEquals("restricted", m.get("status").asText());
        assertFalse(m.get("restrictions").get("canSendMessages").asBoolean());
        assertTrue(m.get("restrictions").get("untilDate").isNull());
        JsonNode chat = json(mockMvc.perform(get("/api/chats/" + f.chat).header("Authorization", f.owner.bearer()))
                .andExpect(status().isOk()));
        boolean found = false;
        for (JsonNode p : chat.get("participants")) {
            if (p.get("userId").asText().equals(f.member.userId())) {
                found = true;
                assertFalse(p.get("restrictions").get("canSendMedia").asBoolean());
            } else {
                assertTrue(p.get("restrictions") == null || p.get("restrictions").isNull());
            }
        }
        assertTrue(found);

        // полный набор прав — снятие
        rec.chatMembers.clear();
        restrict(f.bot, f.chat, f.member.userId(), true, true, true, true, null).andExpect(status().isNoContent());
        assertTrue(restrictions.find(UUID.fromString(f.chat), UUID.fromString(f.member.userId())).isEmpty());
        sendText(f.member, f.chat).andExpect(status().isCreated());
        assertEquals("restricted", rec.chatMembers.get(0).oldStatus());
        assertEquals("member", rec.chatMembers.get(0).newStatus());
        assertEquals("member", json(internal(get(base(f.bot, f.chat) + "/members/" + f.member.userId()), null)).get("status").asText());
        // повторное снятие — без события
        rec.chatMembers.clear();
        restrict(f.bot, f.chat, f.member.userId(), true, true, true, true, null).andExpect(status().isNoContent());
        assertTrue(rec.chatMembers.isEmpty());
    }

    @Test
    void partialRestrictionsBlockOnlyTheirKind() throws Exception {
        var f = fixture();
        UUID fakeId = UUID.randomUUID();

        // нельзя медиа: текст проходит, вложение / контакт — 403
        restrict(f.bot, f.chat, f.member.userId(), true, false, true, true, null).andExpect(status().isNoContent());
        sendText(f.member, f.chat).andExpect(status().isCreated());
        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/messages").header("Authorization", f.member.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"\",\"attachmentIds\":[\"" + fakeId + "\"]}")));
        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/messages").header("Authorization", f.member.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contactUserId\":\"" + f.owner.userId() + "\"}")));

        // нельзя стикеры/GIF/inline
        restrict(f.bot, f.chat, f.member.userId(), true, true, true, false, null).andExpect(status().isNoContent());
        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/messages").header("Authorization", f.member.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"stickerId\":\"" + fakeId + "\"}")));
        sendText(f.member, f.chat).andExpect(status().isCreated());

        // нельзя опросы: текст можно, опрос — нет
        restrict(f.bot, f.chat, f.member.userId(), true, true, false, true, null).andExpect(status().isNoContent());
        String poll = "{\"kind\":\"POLL\",\"question\":\"q\",\"options\":[\"a\",\"b\"]}";
        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/polls").header("Authorization", f.member.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(poll)));
        sendText(f.member, f.chat).andExpect(status().isCreated());
        // у администратора (владельца) ограничений нет
        mockMvc.perform(post("/api/chats/" + f.chat + "/polls").header("Authorization", f.owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(poll)).andExpect(status().isCreated());
    }

    @Test
    void scheduledForwardAndEditAreBlocked() throws Exception {
        var f = fixture();
        String other = createChat(f.member, "GROUP", f.owner);
        String src = json(sendText(f.member, other).andExpect(status().isCreated())).get("id").asText();
        restrict(f.bot, f.chat, f.member.userId(), false, true, true, true, null).andExpect(status().isNoContent());

        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/scheduled-messages")
                .header("Authorization", f.member.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"body\":\"later\",\"sendAt\":\"" + Instant.now().plusSeconds(3600) + "\"}")));
        assertRestricted(mockMvc.perform(post("/api/chats/" + f.chat + "/messages/forward")
                .header("Authorization", f.member.bearer()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"sourceMessageId\":\"" + src + "\"}")));
        // в другом чате ограничения нет
        sendText(f.member, other).andExpect(status().isCreated());
    }

    @Test
    void expiredRestrictionLiftsLazilyAndShortUntilIsPermanent() throws Exception {
        var f = fixture();
        UUID chat = UUID.fromString(f.chat);
        UUID member = UUID.fromString(f.member.userId());

        // срок в прошлом / короче 30 с — навсегда
        restrict(f.bot, f.chat, f.member.userId(), false, false, false, false, Instant.now().minusSeconds(5))
                .andExpect(status().isNoContent());
        assertNull(restrictions.find(chat, member).orElseThrow().untilDate());
        assertRestricted(sendText(f.member, f.chat));

        // истёкшее в БД не мешает и удаляется
        restrictions.save(new ChatRestriction(chat, member, false, false, false, false, f.bot.getId(),
                Instant.now().minusSeconds(60), Instant.now().minusSeconds(3600)));
        sendText(f.member, f.chat).andExpect(status().isCreated());
        assertTrue(restrictions.find(chat, member).isEmpty());

        // срок через час сохраняется
        Instant until = Instant.now().plusSeconds(3600);
        restrict(f.bot, f.chat, f.member.userId(), false, true, true, true, until).andExpect(status().isNoContent());
        assertEquals(until.getEpochSecond(), restrictions.find(chat, member).orElseThrow().untilDate().getEpochSecond());
        internal(get(base(f.bot, f.chat) + "/members/" + f.member.userId()), null)
                .andExpect(jsonPath("$.status").value("restricted"))
                .andExpect(jsonPath("$.restrictions.canSendMedia").value(true));
    }

    @Test
    void restrictRules() throws Exception {
        Auth owner = register();
        Auth member = register();
        Auth outsider = register();
        User bot = newBot();
        String group = createChat(owner, "GROUP", member);
        addBotAs(owner, group, bot, null);

        // бот не админ — 403
        restrict(bot, group, member.userId(), false, false, false, false, null).andExpect(status().isForbidden());
        setRole(owner, group, bot.getId().toString(), "OWNER");

        // владелец — 400, сам бот — 400, не участник — 400, без userId — 400
        restrict(bot, group, owner.userId(), false, false, false, false, null).andExpect(status().isBadRequest());
        restrict(bot, group, bot.getId().toString(), false, false, false, false, null).andExpect(status().isBadRequest());
        restrict(bot, group, outsider.userId(), false, false, false, false, null).andExpect(status().isBadRequest());
        internal(post(base(bot, group) + "/restrictions"), om.createObjectNode()).andExpect(status().isBadRequest());

        // чужой бот — 404
        internal(post(base(newBot(), group) + "/restrictions"), om.createObjectNode().put("userId", member.userId()))
                .andExpect(status().isNotFound());
    }

    @Test
    void adminTargetNeedsOwnerBot() throws Exception {
        Auth owner = register();
        Auth admin = register();
        Auth subscriber = register();
        User bot = newBot();
        String channel = createChat(owner, "CHANNEL", admin, subscriber);
        addBotAs(owner, channel, bot, "ADMIN");
        setRole(owner, channel, subscriber.userId(), "SUBSCRIBER"); // участники при создании канала — ADMIN

        restrict(bot, channel, admin.userId(), false, false, false, false, null).andExpect(status().isForbidden());
        restrict(bot, channel, subscriber.userId(), false, true, true, true, null).andExpect(status().isNoContent());
        setRole(owner, channel, bot.getId().toString(), "OWNER");
        restrict(bot, channel, admin.userId(), false, true, true, true, null).andExpect(status().isNoContent());
    }
}
