package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #424 (часть A): темы форума в группах — включение, права, лента темы, список тем и непрочитанные. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ForumTopicsIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register(String username) throws Exception {
        JsonNode body = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(body.get("accessToken").asText(), body.get("id").asText());
    }

    private String group(Auth owner, Auth... members) throws Exception {
        StringBuilder ids = new StringBuilder();
        for (Auth m : members) ids.append(ids.length() == 0 ? "" : ",").append("\"").append(m.userId()).append("\"");
        return json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"Форум\",\"participantIds\":[" + ids + "]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private void forum(Auth a, String chat, boolean on, int expected) throws Exception {
        mockMvc.perform(patch("/api/chats/{c}/forum", chat).header("Authorization", bearer(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":" + on + "}")).andExpect(status().is(expected));
    }

    private JsonNode createTopic(Auth a, String chat, String title, int expected) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/chats/{c}/topics", chat).header("Authorization", bearer(a))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"" + title + "\",\"iconColor\":16711680,\"iconEmoji\":\"🔥\"}")).andExpect(status().is(expected)).andReturn();
        return expected == 201 ? json(r) : null;
    }

    private JsonNode send(Auth a, String chat, String body, String topicId, int expected) throws Exception {
        String payload = "{\"body\":\"" + body + "\"" + (topicId == null ? "" : ",\"topicId\":\"" + topicId + "\"") + "}";
        MvcResult r = mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(a))
                .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().is(expected)).andReturn();
        return expected == 201 ? json(r) : null;
    }

    private JsonNode feed(Auth a, String chat, String topicId) throws Exception {
        var req = get("/api/chats/{c}/messages", chat).header("Authorization", bearer(a));
        if (topicId != null) req = req.param("topicId", topicId);
        return json(mockMvc.perform(req).andExpect(status().isOk()).andReturn()).get("items");
    }

    private JsonNode topics(Auth a, String chat) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/topics", chat).header("Authorization", bearer(a)))
                .andExpect(status().isOk()).andReturn());
    }

    private JsonNode byId(JsonNode arr, String id) {
        for (JsonNode n : arr) if (id.equals(n.get("id").asText())) return n;
        return null;
    }

    private String generalId(Auth a, String chat) throws Exception {
        for (JsonNode t : topics(a, chat)) if (t.get("general").asBoolean()) return t.get("id").asText();
        fail("no General topic");
        return null;
    }

    @Test
    void forumToggleAndPermissions() throws Exception {
        Auth owner = register("frmowner1"), member = register("frmmember1"), peer = register("frmpeer1");
        String chat = group(owner, member);
        // участник включить не может; до включения темы недоступны (400)
        forum(member, chat, true, 403);
        mockMvc.perform(get("/api/chats/{c}/topics", chat).header("Authorization", bearer(owner))).andExpect(status().isBadRequest());
        // личка — 400
        String direct = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + peer.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        forum(owner, direct, true, 400);

        mockMvc.perform(patch("/api/chats/{c}/forum", chat).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.forum").value(true));
        JsonNode list = topics(owner, chat);
        assertEquals(1, list.size());
        assertTrue(list.get(0).get("general").asBoolean());
        assertEquals("General", list.get(0).get("title").asText());
        // повторное включение не плодит General
        forum(owner, chat, true, 200);
        assertEquals(1, topics(owner, chat).size());

        // чужой (не участник) — 403
        mockMvc.perform(get("/api/chats/{c}/topics", chat).header("Authorization", bearer(peer))).andExpect(status().isForbidden());

        // создание темы участником; переименовать/закрыть: автор и владелец — можно, прочий участник — 403
        Auth other = register("frmother1");
        String chat2 = group(owner, member, other);
        forum(owner, chat2, true, 200);
        JsonNode t = createTopic(member, chat2, "Идеи", 201);
        String tid = t.get("id").asText();
        assertEquals("Идеи", t.get("title").asText());
        assertEquals(16711680, t.get("iconColor").asInt());
        assertFalse(t.get("general").asBoolean());
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat2, tid).header("Authorization", bearer(other))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Хак\"}")).andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat2, tid).header("Authorization", bearer(member))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Идеи 2\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Идеи 2"));
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat2, tid).header("Authorization", bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"closed\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.closed").value(true));
        mockMvc.perform(delete("/api/chats/{c}/topics/{t}", chat2, tid).header("Authorization", bearer(other))).andExpect(status().isForbidden());

        // General не удаляется и не меняется
        String general = generalId(owner, chat2);
        mockMvc.perform(delete("/api/chats/{c}/topics/{t}", chat2, general).header("Authorization", bearer(owner))).andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat2, general).header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"x\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/chats/{c}/topics/{t}", chat2, tid).header("Authorization", bearer(member))).andExpect(status().isNoContent());
        assertEquals(1, topics(owner, chat2).size());
    }

    @Test
    void messagesRoutingAndFeedFilter() throws Exception {
        Auth owner = register("frmowner2"), member = register("frmmember2"), peer = register("frmpeer2");
        String chat = group(owner, member);
        JsonNode old = send(owner, chat, "до форума", null, 201);
        assertTrue(old.get("topicId").isNull());
        forum(owner, chat, true, 200);

        String idea = createTopic(member, chat, "Идеи", 201).get("id").asText();
        String bugs = createTopic(owner, chat, "Баги", 201).get("id").asText();
        String general = generalId(owner, chat);

        JsonNode inIdea = send(member, chat, "идея 1", idea, 201);
        assertEquals(idea, inIdea.get("topicId").asText());
        send(owner, chat, "баг 1", bugs, 201);
        JsonNode noTopic = send(owner, chat, "без темы", null, 201);
        assertTrue(noTopic.get("topicId").isNull());

        // чужой topicId (из другого форума) и вне форума — 400
        String otherChat = group(owner, member);
        forum(owner, otherChat, true, 200);
        send(owner, otherChat, "x", idea, 400);
        String plain = group(owner, member);
        send(owner, plain, "x", idea, 400);
        mockMvc.perform(get("/api/chats/{c}/messages", plain).header("Authorization", bearer(owner)).param("topicId", idea))
                .andExpect(status().isBadRequest());

        // ленты
        assertEquals(1, feed(owner, chat, idea).size());
        assertEquals("идея 1", feed(owner, chat, idea).get(0).get("body").asText());
        assertEquals(1, feed(owner, chat, bugs).size());
        JsonNode gen = feed(owner, chat, general);
        assertEquals(2, gen.size()); // старое + «без темы»
        assertEquals(4, feed(owner, chat, null).size()); // без topicId — вся лента (совместимость)

        // закрытая тема: пишут автор темы и владелец; прочий участник — 403
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat, idea).header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content("{\"closed\":true}")).andExpect(status().isOk());
        send(owner, chat, "владелец в закрытую", idea, 201);
        send(member, chat, "автор в закрытую", idea, 201);
        Auth third = register("frmthird2");
        String chat3 = group(owner, member, third);
        forum(owner, chat3, true, 200);
        String t3 = createTopic(member, chat3, "Закрытая", 201).get("id").asText();
        mockMvc.perform(patch("/api/chats/{c}/topics/{t}", chat3, t3).header("Authorization", bearer(member))
                .contentType(MediaType.APPLICATION_JSON).content("{\"closed\":true}")).andExpect(status().isOk());
        send(third, chat3, "чужой в закрытую", t3, 403);

        // выключение форума: темы и topicId сохраняются, без topicId лента общая
        forum(owner, chat, false, 200);
        assertEquals(6, feed(owner, chat, null).size());
        JsonNode afterOff = send(member, chat, "после выключения", null, 201);
        assertTrue(afterOff.get("topicId").isNull());
        send(member, chat, "нельзя", idea, 400);
        forum(owner, chat, true, 200);
        assertEquals(3, feed(owner, chat, idea).size());
        assertNotNull(peer);
    }

    @Test
    void topicListUnreadAndRead() throws Exception {
        Auth owner = register("frmowner3"), member = register("frmmember3");
        String chat = group(owner, member);
        forum(owner, chat, true, 200);
        String idea = createTopic(owner, chat, "Идеи", 201).get("id").asText();
        String bugs = createTopic(owner, chat, "Баги", 201).get("id").asText();
        String general = generalId(member, chat);

        JsonNode idea1 = send(owner, chat, "идея 1", idea, 201);
        send(owner, chat, "идея 2", idea, 201);
        JsonNode bug1 = send(owner, chat, "баг 1", bugs, 201);
        // #629: уведомления получателя (их пишет spiritus-notification, здесь — вручную)
        for (JsonNode m : new JsonNode[]{idea1, bug1}) {
            jdbc.update("insert into notifications (id, message_id, recipient_id, chat_id, type, is_read, created_at) "
                    + "values (?, ?, ?, ?, 'MESSAGE', false, ?)", UUID.randomUUID(), UUID.fromString(m.get("id").asText()),
                    UUID.fromString(member.userId()), UUID.fromString(chat), java.sql.Timestamp.from(java.time.Instant.now()));
        }
        send(owner, chat, "общее", null, 201);
        send(member, chat, "моё в идеях", idea, 201);

        JsonNode list = topics(member, chat);
        assertTrue(list.get(0).get("general").asBoolean()); // General первой
        assertEquals(2, byId(list, idea).get("unreadCount").asInt());
        assertEquals(1, byId(list, bugs).get("unreadCount").asInt());
        assertEquals(1, byId(list, general).get("unreadCount").asInt());
        assertEquals("моё в идеях", byId(list, idea).get("lastMessage").get("body").asText());
        assertEquals("баг 1", byId(list, bugs).get("lastMessage").get("body").asText());
        assertEquals("общее", byId(list, general).get("lastMessage").get("body").asText());
        assertEquals("Идеи", byId(list, idea).get("title").asText());
        assertEquals("🔥", byId(list, idea).get("iconEmoji").asText());
        assertFalse(byId(list, idea).get("closed").asBoolean());

        long chatUnreadBefore = json(mockMvc.perform(get("/api/chats/{c}", chat).header("Authorization", bearer(member)))
                .andExpect(status().isOk()).andReturn()).get("unreadCount").asLong();

        mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, idea).header("Authorization", bearer(member)))
                .andExpect(status().isNoContent());
        list = topics(member, chat);
        assertEquals(0, byId(list, idea).get("unreadCount").asInt());
        // уведомление темы закрыто, чужой темы — нет
        assertEquals(1, jdbc.queryForObject("select count(*) from notifications where is_read = false and chat_id = ?",
                Integer.class, java.util.UUID.fromString(chat)));
        assertEquals(1, byId(list, bugs).get("unreadCount").asInt());
        mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, general).header("Authorization", bearer(member)))
                .andExpect(status().isNoContent());
        assertEquals(0, byId(topics(member, chat), general).get("unreadCount").asInt());

        // #629: счётчик чата уменьшился на прочитанные темы (идеи 2 + General 1); остался «баг 1»
        assertEquals(4, chatUnreadBefore);
        assertEquals(1, chatUnread(member, chat));
        mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, bugs).header("Authorization", bearer(member)))
                .andExpect(status().isNoContent());
        assertEquals(0, chatUnread(member, chat));
        // и в списке чатов (батч)
        assertEquals(0, chatInList(member, chat).get("unreadCount").asInt());

        // новое сообщение в теме снова непрочитанное
        Thread.sleep(5);
        send(owner, chat, "идея 3", idea, 201);
        assertEquals(1, byId(topics(member, chat), idea).get("unreadCount").asInt());
        assertEquals(1, chatUnread(member, chat));
        assertEquals(1, chatInList(member, chat).get("unreadCount").asInt());

        // удаление темы: сообщения исчезают из ленты, тема — из списка; закреп из темы снимается
        JsonNode pinMsg = send(owner, chat, "закреплю", bugs, 201);
        mockMvc.perform(put("/api/chats/{c}/pinned-messages/{m}", chat, pinMsg.get("id").asText()).header("Authorization", bearer(owner)))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(delete("/api/chats/{c}/topics/{t}", chat, bugs).header("Authorization", bearer(owner))).andExpect(status().isNoContent());
        assertNull(byId(topics(owner, chat), bugs));
        // удалённая тема не оставляет следов ни в общей ленте, ни в General
        for (JsonNode m : feed(owner, chat, null)) {
            assertFalse(m.get("deleted").asBoolean());
            assertNotEquals("баг 1", m.get("body").asText());
        }
        for (JsonNode m : feed(owner, chat, general)) assertFalse(m.get("deleted").asBoolean());
        assertTrue(json(mockMvc.perform(get("/api/chats/{c}", chat).header("Authorization", bearer(owner)))
                .andExpect(status().isOk()).andReturn()).get("pinnedMessage").isNull());
        mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, bugs).header("Authorization", bearer(member))).andExpect(status().isNotFound());
    }

    private void mention(JsonNode msg, Auth who) {
        jdbc.update("insert into message_mentions (id, message_id, user_id, created_at) values (?, ?, ?, ?)",
                UUID.randomUUID(), UUID.fromString(msg.get("id").asText()), UUID.fromString(who.userId()),
                java.sql.Timestamp.from(java.time.Instant.now()));
    }

    /** #677: счётчики форума (сообщения и упоминания) в списке чатов гаснут вместе с прочтением тем. */
    @Test
    void forumListCountersFollowTopicReads() throws Exception {
        Auth owner = register("frmowner677"), member = register("frmmember677");
        String chat = group(owner, member);
        forum(owner, chat, true, 200);
        String a = createTopic(owner, chat, "А", 201).get("id").asText();
        String b = createTopic(owner, chat, "Б", 201).get("id").asText();
        String general = generalId(member, chat);

        mention(send(owner, chat, "в А", a, 201), member);
        send(owner, chat, "в А ещё", a, 201);
        mention(send(owner, chat, "в Б", b, 201), member);
        mention(send(owner, chat, "в General", null, 201), member);

        assertEquals(4, chatInList(member, chat).get("unreadCount").asInt());
        assertEquals(3, chatInList(member, chat).get("mentionUnreadCount").asInt());

        Thread.sleep(5);
        for (String t : new String[]{a, general}) {
            mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, t).header("Authorization", bearer(member)))
                    .andExpect(status().isNoContent());
        }
        assertEquals(1, chatInList(member, chat).get("unreadCount").asInt());
        assertEquals(1, chatInList(member, chat).get("mentionUnreadCount").asInt());
        assertEquals(1, json(mockMvc.perform(get("/api/chats/{c}", chat).header("Authorization", bearer(member)))
                .andReturn()).get("mentionUnreadCount").asInt());

        mockMvc.perform(post("/api/chats/{c}/topics/{t}/read", chat, b).header("Authorization", bearer(member)))
                .andExpect(status().isNoContent());
        assertEquals(0, chatInList(member, chat).get("unreadCount").asInt());
        assertEquals(0, chatInList(member, chat).get("mentionUnreadCount").asInt());
    }

    private JsonNode muteTopic(Auth a, String chat, String topic, String body, int expected) throws Exception {
        MvcResult r = mockMvc.perform(patch("/api/chats/{c}/topics/{t}/notifications", chat, topic)
                .header("Authorization", bearer(a)).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected)).andReturn();
        return expected == 200 ? json(r) : null;
    }

    /** #621: mute темы личный, доступен любому участнику (и для General), отражается в mutedUntil списка. */
    @Test
    void topicMuteIsPersonal() throws Exception {
        Auth owner = register("frmowner4"), member = register("frmmember4"), peer = register("frmpeer4");
        String chat = group(owner, member);
        forum(owner, chat, true, 200);
        String idea = createTopic(owner, chat, "Идеи", 201).get("id").asText();
        String general = generalId(member, chat);

        assertTrue(byId(topics(member, chat), idea).get("mutedUntil").isNull());
        // «навсегда» без даты; обычный участник, не автор темы
        JsonNode r = muteTopic(member, chat, idea, "{\"muted\":true}", 200);
        assertFalse(r.get("mutedUntil").isNull());
        assertTrue(java.time.Instant.parse(r.get("mutedUntil").asText()).isAfter(java.time.Instant.now().plusSeconds(86400L * 365)));
        // личное: у владельца не видно, в списке участника есть; другие темы не затронуты
        assertTrue(byId(topics(owner, chat), idea).get("mutedUntil").isNull());
        JsonNode list = topics(member, chat);
        assertFalse(byId(list, idea).get("mutedUntil").isNull());
        assertTrue(byId(list, general).get("mutedUntil").isNull());
        // General тоже можно, с датой
        String until = java.time.Instant.now().plusSeconds(3600).toString();
        assertEquals(until, muteTopic(member, chat, general, "{\"muted\":true,\"mutedUntil\":\"" + until + "\"}", 200)
                .get("mutedUntil").asText());
        // дата в прошлом - 400, состояние не меняется
        muteTopic(member, chat, idea, "{\"muted\":true,\"mutedUntil\":\"2020-01-01T00:00:00Z\"}", 400);
        assertFalse(byId(topics(member, chat), idea).get("mutedUntil").isNull());
        // чужой (не участник) - 403; неизвестная тема - 404
        muteTopic(peer, chat, idea, "{\"muted\":true}", 403);
        muteTopic(member, chat, UUID.randomUUID().toString(), "{\"muted\":true}", 404);
        // снятие
        assertTrue(muteTopic(member, chat, idea, "{\"muted\":false}", 200).get("mutedUntil").isNull());
        assertTrue(byId(topics(member, chat), idea).get("mutedUntil").isNull());
        // не форум - 400
        String plain = group(owner, member);
        muteTopic(member, plain, idea, "{\"muted\":true}", 400);
    }

    private long chatUnread(Auth who, String chat) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}", chat).header("Authorization", bearer(who)))
                .andExpect(status().isOk()).andReturn()).get("unreadCount").asLong();
    }

    /** Чат из {@code GET /api/chats}; падает, если его там нет. */
    private JsonNode chatInList(Auth who, String chat) throws Exception {
        JsonNode items = json(mockMvc.perform(get("/api/chats").header("Authorization", bearer(who)))
                .andExpect(status().isOk()).andReturn()).get("items");
        for (JsonNode c : items) if (chat.equals(c.get("id").asText())) return c;
        throw new AssertionError("чат " + chat + " не найден в списке");
    }

    private long threadNum(String topicId) {
        return jdbc.queryForObject("SELECT thread_num FROM chat_topics WHERE id = ?", Long.class, java.util.UUID.fromString(topicId));
    }

    /** #750: номер темы стабилен: General = 1, остальные по порядку создания, удалённые номера не переиспользуются. */
    @Test
    void threadNumbersAreStablePerChat() throws Exception {
        Auth owner = register("frmnum1"), member = register("frmnum2");
        String chat = group(owner, member);
        forum(owner, chat, true, 200);
        String general = generalId(owner, chat);
        String a = createTopic(owner, chat, "A", 201).get("id").asText();
        String b = createTopic(member, chat, "B", 201).get("id").asText();
        assertEquals(1L, threadNum(general));
        assertEquals(2L, threadNum(a));
        assertEquals(3L, threadNum(b));

        mockMvc.perform(delete("/api/chats/{c}/topics/{t}", chat, b).header("Authorization", bearer(owner))).andExpect(status().isNoContent());
        String c = createTopic(owner, chat, "C", 201).get("id").asText();
        assertEquals(4L, threadNum(c));

        // повторное включение форума не меняет номера; в другом чате нумерация своя
        forum(owner, chat, false, 200);
        forum(owner, chat, true, 200);
        assertEquals(1L, threadNum(generalId(owner, chat)));
        String other = group(owner, member);
        forum(owner, other, true, 200);
        assertEquals(2L, threadNum(createTopic(owner, other, "X", 201).get("id").asText()));
    }
}
