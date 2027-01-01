package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GetUpdatesTest extends AbstractBotApiTest {
    private static String url(String method) { return "/bot" + TOKEN + "/" + method; }

    private int count() { return jdbc.queryForObject("SELECT COUNT(*) FROM bot_updates", Integer.class); }

    @Test
    void returnsStoredUpdatesInOrder() throws Exception {
        deliver("message", messageEvent(1, "a"));
        deliver("message", messageEvent(2, "b"));
        mvc.perform(get(url("getUpdates"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].update_id").value(1))
                .andExpect(jsonPath("$.result[1].message.text").value("b"));
    }

    @Test
    void limitIsAppliedAndClampedTo100() throws Exception {
        for (int i = 1; i <= 3; i++) deliver("message", messageEvent(i, "m" + i));
        mvc.perform(get(url("getUpdates")).param("limit", "2")).andExpect(jsonPath("$.result.length()").value(2));
        mvc.perform(get(url("getUpdates")).param("limit", "0")).andExpect(jsonPath("$.result.length()").value(1));
        mvc.perform(get(url("getUpdates")).param("limit", "1000")).andExpect(jsonPath("$.result.length()").value(3));
    }

    @Test
    void offsetAcknowledgesAndDeletesOlder() throws Exception {
        for (int i = 1; i <= 3; i++) deliver("message", messageEvent(i, "m" + i));
        mvc.perform(get(url("getUpdates")).param("offset", "3"))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].update_id").value(3));
        assertEquals(1, count()); // 1 и 2 удалены (<= offset-1)
    }

    @Test
    void withoutOffsetUpdatesAreRepeated() throws Exception {
        deliver("message", messageEvent(1, "a"));
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(1));
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(1));
        assertEquals(1, count());
    }

    @Test
    void allowedUpdatesFiltersAndIsRemembered() throws Exception {
        deliver("message", messageEvent(1, "a"));
        var cb = json.createObjectNode();
        cb.put("callbackId", java.util.UUID.randomUUID().toString());
        cb.put("botUserId", BOT.toString());
        cb.put("fromUserId", HUMAN.toString());
        cb.put("chatId", CHAT.toString());
        cb.put("messageId", java.util.UUID.randomUUID().toString());
        cb.put("chatSeq", 1);
        cb.put("data", "d");
        cb.put("createdAt", "2026-12-31T10:00:00Z");
        deliver("callback_query", cb);

        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_updates\":[\"callback_query\"]}"))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].callback_query.data").value("d"));
        // запомнилось: без параметра фильтр действует
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(1));
        // form-вариант: JSON-строка; пустой список — снова все типы
        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("allowed_updates", "[]"))
                .andExpect(jsonPath("$.result.length()").value(2));
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(2));
    }

    @Test
    void badAllowedUpdatesIs400() throws Exception {
        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_updates\":\"message\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void longPollWakesAfterInsert() throws Exception {
        MvcResult pending = mvc.perform(get(url("getUpdates")).param("timeout", "30"))
                .andExpect(request().asyncStarted()).andReturn();
        deliver("message", messageEvent(1, "late"));
        mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].message.text").value("late"));
    }

    @Test
    void zeroTimeoutAnswersImmediatelyWithEmptyList() throws Exception {
        mvc.perform(get(url("getUpdates")).param("timeout", "0")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.result.length()").value(0));
    }

    @Test
    void timeoutAboveFiftyIsClampedNotRejected() throws Exception {
        MvcResult pending = mvc.perform(get(url("getUpdates")).param("timeout", "9999"))
                .andExpect(request().asyncStarted()).andReturn();
        deliver("message", messageEvent(1, "x"));
        mvc.perform(asyncDispatch(pending)).andExpect(jsonPath("$.result.length()").value(1));
    }

    @Test
    void cleanupJobDeletesOlderThan24h() {
        Instant now = Instant.now();
        insertRaw(1, "message", now.minus(Duration.ofHours(25)));
        insertRaw(2, "message", now.minus(Duration.ofHours(23)));
        CleanupJob job = new CleanupJob(store, 24);
        assertEquals(1, job.cleanup(now));
        assertEquals(1, count());
        assertTrue(store.fetch(BOT, 0, 10, null).stream().allMatch(u -> u.updateId() == 2));
    }

    @Test
    void messageReactionOnlyWithExplicitAllowedUpdates() throws Exception {
        deliver("message", messageEvent(1, "a"));
        var r = json.createObjectNode();
        r.put("botUserId", BOT.toString());
        r.put("chatId", CHAT.toString());
        r.put("messageId", java.util.UUID.randomUUID().toString());
        r.put("chatSeq", 1);
        r.put("userId", HUMAN.toString());
        r.put("newEmoji", "\uD83D\uDC4D");
        r.put("createdAt", "2026-12-31T10:00:00Z");
        deliver("message_reaction", r);
        assertEquals(2, count());
        // по умолчанию реакции не приходят, а message - приходит
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].message.text").value("a"));
        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_JSON).content("{\"allowed_updates\":[]}"))
                .andExpect(jsonPath("$.result.length()").value(1));
        // явный запрос - приходят; список запоминается
        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_updates\":[\"message\",\"message_reaction\"]}"))
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[1].message_reaction.new_reaction[0].emoji").value("\uD83D\uDC4D"));
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(2));
    }

    @Test
    void chatMemberIsDeliveredOnlyWithExplicitAllowedUpdates() throws Exception {
        com.fasterxml.jackson.databind.node.ObjectNode c = json.createObjectNode();
        c.put("chatId", CHAT.toString());
        c.put("botUserId", BOT.toString());
        c.put("userId", HUMAN.toString());
        c.put("fromUserId", HUMAN.toString());
        c.put("oldStatus", "left");
        c.put("newStatus", "member");
        c.put("createdAt", "2026-12-31T10:00:00Z");
        deliver("chat_member", c);
        deliver("message", messageEvent(1, "a"));
        com.fasterxml.jackson.databind.node.ObjectNode e = messageEvent(2, "b");
        e.put("editedAt", "2026-12-31T10:05:00Z");
        deliver("edited_message", e);
        // по умолчанию: message и edited_message, но не chat_member
        mvc.perform(get(url("getUpdates"))).andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[1].edited_message.edit_date").value(1798711500L));
        mvc.perform(post(url("getUpdates")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowed_updates\":[\"chat_member\"]}"))
                .andExpect(jsonPath("$.result.length()").value(1))
                .andExpect(jsonPath("$.result[0].chat_member.new_chat_member.status").value("member"));
    }
}
