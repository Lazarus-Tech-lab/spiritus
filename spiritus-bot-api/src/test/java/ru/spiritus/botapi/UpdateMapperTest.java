package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateMapperTest extends AbstractBotApiTest {
    @Autowired UpdateMapper mapper;

    private JsonNode map(String type, ObjectNode event) throws Exception {
        UpdateMapper.Mapped m = mapper.map(type, event);
        return json.readTree(m.payload().apply(7));
    }

    @Test
    void messageWithCommand() throws Exception {
        JsonNode u = map("message", messageEvent(5, "/start payload"));
        assertEquals(7, u.get("update_id").asLong());
        JsonNode m = u.get("message");
        assertEquals(5, m.get("message_id").asLong());
        assertEquals(222, m.get("from").get("id").asLong());
        assertFalse(m.get("from").get("is_bot").asBoolean());
        assertEquals("Alice", m.get("from").get("first_name").asText());
        assertEquals(333, m.get("chat").get("id").asLong());
        assertEquals("private", m.get("chat").get("type").asText());
        assertEquals(1798711200L, m.get("date").asLong());
        assertEquals("/start payload", m.get("text").asText());
        JsonNode ent = m.get("entities").get(0);
        assertEquals("bot_command", ent.get("type").asText());
        assertEquals(0, ent.get("offset").asInt());
        assertEquals(6, ent.get("length").asInt());
    }

    @Test
    void plainTextHasNoEntities() throws Exception {
        JsonNode m = map("message", messageEvent(6, "привет")).get("message");
        assertNull(m.get("entities"));
        assertNull(m.get("reply_markup"));
    }

    @Test
    void replyMarkupStringIsParsed() throws Exception {
        ObjectNode e = messageEvent(8, "x");
        e.put("replyMarkup", "{\"inline_keyboard\":[[{\"text\":\"A\",\"callback_data\":\"a\"}]]}");
        JsonNode m = map("message", e).get("message");
        assertEquals("a", m.get("reply_markup").get("inline_keyboard").get(0).get(0).get("callback_data").asText());
    }

    @Test
    void numericCreatedAtIsAccepted() throws Exception {
        ObjectNode e = messageEvent(9, "x");
        e.put("createdAt", 1798711200.123);
        assertEquals(1798711200L, map("message", e).get("message").get("date").asLong());
    }

    @Test
    void callbackQuery() throws Exception {
        UUID cb = UUID.randomUUID();
        ObjectNode e = json.createObjectNode();
        e.put("callbackId", cb.toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("chatId", CHAT.toString());
        e.put("messageId", UUID.randomUUID().toString());
        e.put("chatSeq", 12);
        e.put("data", "btn:1");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode c = map("callback_query", e).get("callback_query");
        assertEquals(cb.toString(), c.get("id").asText());
        assertEquals(222, c.get("from").get("id").asLong());
        assertEquals(12, c.get("message").get("message_id").asLong());
        assertTrue(c.get("message").get("from").get("is_bot").asBoolean());
        assertEquals(333, c.get("message").get("chat").get("id").asLong());
        assertEquals("btn:1", c.get("data").asText());
        assertEquals("333", c.get("chat_instance").asText());
    }

    @Test
    void inlineQueryAndChosenResult() throws Exception {
        UUID q = UUID.randomUUID();
        ObjectNode e = json.createObjectNode();
        e.put("queryId", q.toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("query", "cats");
        e.put("offset", "");
        e.put("chatType", "DIRECT");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode i = map("inline_query", e).get("inline_query");
        assertEquals(q.toString(), i.get("id").asText());
        assertEquals("cats", i.get("query").asText());
        assertEquals("", i.get("offset").asText());
        assertEquals("private", i.get("chat_type").asText());

        e.put("resultId", "r1");
        JsonNode ch = map("chosen_inline_result", e).get("chosen_inline_result");
        assertEquals("r1", ch.get("result_id").asText());
        assertEquals(222, ch.get("from").get("id").asLong());
        assertEquals("cats", ch.get("query").asText());
    }

    @Test
    void unknownTypeOrMissingUserIsSkipped() {
        assertNull(mapper.map("poll", messageEvent(1, "x")));
        ObjectNode e = messageEvent(1, "x");
        e.put("fromUserId", UUID.randomUUID().toString());
        assertNull(mapper.map("message", e));
    }

    @Test
    void listenerStoresUpdateWithIncreasingIds() {
        deliver("message", messageEvent(1, "a"));
        deliver("message", messageEvent(2, "b"));
        assertEquals(2L, jdbc.queryForObject("SELECT last_update_id FROM bots WHERE user_id = ?", Long.class, BOT));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM bot_updates", Integer.class));
        assertEquals("message", jdbc.queryForObject(
                "SELECT type FROM bot_updates WHERE update_id = 1", String.class));
    }

    @Test
    void messageWithAttachmentCarriesFileIdAndCaption() throws Exception {
        UUID file = UUID.randomUUID();
        ObjectNode e = messageEvent(1, "look");
        var arr = e.putArray("attachments");
        arr.addObject().put("fileId", file.toString()).put("kind", "IMAGE").put("fileName", "a.png")
                .put("contentType", "image/png").put("sizeBytes", 12);
        JsonNode m = map("message", e).get("message");
        assertEquals("look", m.get("caption").asText());
        assertTrue(m.path("text").isMissingNode());
        assertEquals(file.toString(), m.get("photo").get(0).get("file_id").asText());
        assertEquals(12, m.get("photo").get(0).get("file_size").asInt());

        e = messageEvent(2, "");
        e.putArray("attachments").addObject().put("fileId", file.toString()).put("kind", "VOICE").put("fileName", "v.ogg")
                .put("contentType", "audio/ogg").put("sizeBytes", 5).put("durationSec", 7);
        m = map("message", e).get("message");
        assertEquals(7, m.get("voice").get("duration").asInt());
        assertEquals(file.toString(), m.get("voice").get("file_id").asText());

        e = messageEvent(3, null);
        e.putArray("attachments").addObject().put("fileId", file.toString()).put("kind", "DOCUMENT").put("fileName", "d.pdf")
                .put("contentType", "application/pdf").put("sizeBytes", 9);
        m = map("message", e).get("message");
        assertEquals("d.pdf", m.get("document").get("file_name").asText());
    }

    @Test
    void messageWithoutAttachmentsFieldStillMaps() throws Exception {
        JsonNode m = map("message", messageEvent(1, "hello")).get("message");
        assertEquals("hello", m.get("text").asText());
        assertTrue(m.path("photo").isMissingNode());
    }

    private UUID group(String type, String title) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 444, ?, ?)", id, type, title);
        return id;
    }

    @Test
    void groupMessageHasGroupChatTitleAndEntities() throws Exception {
        UUID g = group("GROUP", "Team");
        ObjectNode e = messageEvent(10, "/cmd@testbot hi @alice");
        e.put("chatId", g.toString());
        JsonNode m = map("message", e).get("message");
        assertEquals("group", m.get("chat").get("type").asText());
        assertEquals("Team", m.get("chat").get("title").asText());
        assertEquals(222, m.get("from").get("id").asLong());
        assertEquals("bot_command", m.get("entities").get(0).get("type").asText());
        assertEquals(12, m.get("entities").get(0).get("length").asInt());
        assertEquals("mention", m.get("entities").get(1).get("type").asText());
        assertEquals(16, m.get("entities").get(1).get("offset").asInt());
        assertEquals(6, m.get("entities").get(1).get("length").asInt());
    }

    @Test
    void channelPostHasSenderChatAndNoFrom() throws Exception {
        UUID c = group("CHANNEL", "News");
        ObjectNode e = messageEvent(11, "новость");
        e.put("chatId", c.toString());
        JsonNode u = map("channel_post", e);
        assertNull(u.get("message"));
        JsonNode m = u.get("channel_post");
        assertNull(m.get("from"));
        assertEquals("channel", m.get("chat").get("type").asText());
        assertEquals(444, m.get("sender_chat").get("id").asLong());
        assertEquals("News", m.get("sender_chat").get("title").asText());
        assertEquals("новость", m.get("text").asText());
    }

    @Test
    void myChatMemberCarriesStatuses() throws Exception {
        UUID c = group("CHANNEL", "News");
        ObjectNode e = json.createObjectNode();
        e.put("chatId", c.toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("oldStatus", "left");
        e.put("newStatus", "administrator");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode u = map("my_chat_member", e);
        JsonNode m = u.get("my_chat_member");
        assertEquals(444, m.get("chat").get("id").asLong());
        assertEquals("channel", m.get("chat").get("type").asText());
        assertEquals(222, m.get("from").get("id").asLong());
        assertEquals("left", m.get("old_chat_member").get("status").asText());
        assertEquals(111, m.get("old_chat_member").get("user").get("id").asLong());
        JsonNode admin = m.get("new_chat_member");
        assertEquals("administrator", admin.get("status").asText());
        assertTrue(admin.get("can_post_messages").asBoolean());
        assertTrue(admin.has("can_be_edited") && admin.has("is_anonymous") && admin.has("can_invite_users"));

        e.put("newStatus", "kicked");
        assertEquals(0, map("my_chat_member", e).get("my_chat_member").get("new_chat_member").get("until_date").asInt());
        e.remove("newStatus");
        assertNull(mapper.map("my_chat_member", e));
    }

    @Test
    void messageReactionMapsOldAndNewEmoji() throws Exception {
        ObjectNode e = json.createObjectNode();
        e.put("botUserId", BOT.toString());
        e.put("chatId", CHAT.toString());
        e.put("messageId", UUID.randomUUID().toString());
        e.put("chatSeq", 9);
        e.put("userId", HUMAN.toString());
        e.put("newEmoji", "\uD83D\uDC4D");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode r = map("message_reaction", e).get("message_reaction");
        assertEquals(9, r.get("message_id").asLong());
        assertEquals(333, r.get("chat").get("id").asLong());
        assertEquals(222, r.get("user").get("id").asLong());
        assertEquals(0, r.get("old_reaction").size());
        assertEquals("emoji", r.get("new_reaction").get(0).get("type").asText());
        assertEquals("\uD83D\uDC4D", r.get("new_reaction").get(0).get("emoji").asText());
        e.put("oldEmoji", "\uD83D\uDC4D");
        e.putNull("newEmoji");
        r = map("message_reaction", e).get("message_reaction");
        assertEquals(1, r.get("old_reaction").size());
        assertEquals(0, r.get("new_reaction").size());
        e.remove("userId");
        assertNull(mapper.map("message_reaction", e));
    }

    private void forumChat() {
        jdbc.update("UPDATE chats SET type = 'GROUP', is_forum = TRUE, title = 'Forum' WHERE id = ?", CHAT);
    }

    @Test
    void messageFromForumTopicCarriesThread() throws Exception {
        forumChat();
        ObjectNode e = messageEvent(11, "hi");
        e.put("threadNum", 5);
        JsonNode m = map("message", e).get("message");
        assertEquals(5, m.get("message_thread_id").asLong());
        assertTrue(m.get("is_topic_message").asBoolean());
        assertTrue(m.get("chat").get("is_forum").asBoolean());
    }

    @Test
    void generalOrNonForumMessageHasNoThread() throws Exception {
        forumChat();
        JsonNode general = map("message", messageEvent(12, "hi")).get("message");
        assertNull(general.get("message_thread_id"));
        assertNull(general.get("is_topic_message"));
        assertTrue(general.get("chat").get("is_forum").asBoolean());
        jdbc.update("UPDATE chats SET is_forum = FALSE WHERE id = ?", CHAT);
        ObjectNode e = messageEvent(13, "hi");
        e.put("threadNum", 5);
        JsonNode plain = map("message", e).get("message");
        assertNull(plain.get("message_thread_id"));
        assertNull(plain.get("chat").get("is_forum"));
    }

    @Test
    void callbackMessageFromTopicCarriesThread() throws Exception {
        forumChat();
        UUID topic = UUID.randomUUID();
        UUID msg = UUID.randomUUID();
        jdbc.update("INSERT INTO chat_topics (id, chat_id, thread_num, is_general) VALUES (?, ?, 6, FALSE)", topic, CHAT);
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq, topic_id) VALUES (?, ?, 21, ?)", msg, CHAT, topic);
        ObjectNode e = json.createObjectNode();
        e.put("callbackId", UUID.randomUUID().toString());
        e.put("botUserId", BOT.toString());
        e.put("fromUserId", HUMAN.toString());
        e.put("chatId", CHAT.toString());
        e.put("messageId", msg.toString());
        e.put("chatSeq", 21);
        e.put("data", "x");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode m = map("callback_query", e).get("callback_query").get("message");
        assertEquals(6, m.get("message_thread_id").asLong());
        assertTrue(m.get("is_topic_message").asBoolean());
        e.put("messageId", UUID.randomUUID().toString());
        assertNull(map("callback_query", e).get("callback_query").get("message").get("message_thread_id"));
    }

    @Test
    void editedMessageCarriesEditDate() throws Exception {
        ObjectNode e = messageEvent(5, "правка");
        e.put("editedAt", "2026-12-31T10:05:00Z");
        JsonNode m = map("edited_message", e).get("edited_message");
        assertEquals(5, m.get("message_id").asLong());
        assertEquals("правка", m.get("text").asText());
        assertEquals(1798711500L, m.get("edit_date").asLong());
        assertEquals(1798711200L, m.get("date").asLong());
        assertNull(map("edited_message", e).get("message"));
    }

    @Test
    void editedChannelPostHasSenderChat() throws Exception {
        UUID c = group("CHANNEL", "News");
        ObjectNode e = messageEvent(8, "пост 2");
        e.put("chatId", c.toString());
        e.put("editedAt", 1798711500);
        JsonNode m = map("edited_channel_post", e).get("edited_channel_post");
        assertEquals("channel", m.get("chat").get("type").asText());
        assertEquals("channel", m.get("sender_chat").get("type").asText());
        assertNull(m.get("from"));
        assertEquals(1798711500L, m.get("edit_date").asLong());
    }

    /** #752: member -> restricted несёт права и until_date; restricted -> member — обычный member. */
    @Test
    void chatMemberRestrictedCarriesPermissions() throws Exception {
        UUID c = group("GROUP", "Team");
        ObjectNode e = json.createObjectNode();
        e.put("chatId", c.toString());
        e.put("botUserId", BOT.toString());
        e.put("userId", HUMAN.toString());
        e.put("fromUserId", BOT.toString());
        e.put("oldStatus", "member");
        e.put("newStatus", "restricted");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        ObjectNode r = e.putObject("restrictions");
        r.put("canSendMessages", true).put("canSendMedia", false).put("canSendPolls", true).put("canSendOther", false);
        r.put("untilDate", "2027-01-05T10:00:00Z");
        JsonNode m = map("chat_member", e).get("chat_member");
        assertEquals("member", m.get("old_chat_member").get("status").asText());
        JsonNode n = m.get("new_chat_member");
        assertEquals("restricted", n.get("status").asText());
        assertEquals(222, n.get("user").get("id").asLong());
        assertTrue(n.get("is_member").asBoolean());
        assertTrue(n.get("can_send_messages").asBoolean() && n.get("can_send_polls").asBoolean());
        assertFalse(n.get("can_send_photos").asBoolean() || n.get("can_send_video_notes").asBoolean()
                || n.get("can_send_other_messages").asBoolean());
        assertEquals(java.time.Instant.parse("2027-01-05T10:00:00Z").getEpochSecond(), n.get("until_date").asLong());

        e.put("oldStatus", "restricted").put("newStatus", "member");
        e.remove("restrictions");
        JsonNode back = map("chat_member", e).get("chat_member");
        assertEquals("restricted", back.get("old_chat_member").get("status").asText());
        assertTrue(back.get("old_chat_member").has("can_send_messages"), "обязательные поля restricted есть и без прав в событии");
        assertEquals("member", back.get("new_chat_member").get("status").asText());
    }

    @Test
    void chatMemberDescribesTargetUserNotBot() throws Exception {
        UUID c = group("GROUP", "Team");
        ObjectNode e = json.createObjectNode();
        e.put("chatId", c.toString());
        e.put("botUserId", BOT.toString());
        e.put("userId", HUMAN.toString());
        e.put("fromUserId", BOT.toString());
        e.put("oldStatus", "member");
        e.put("newStatus", "kicked");
        e.put("createdAt", "2026-12-31T10:00:00Z");
        JsonNode m = map("chat_member", e).get("chat_member");
        assertEquals(444, m.get("chat").get("id").asLong());
        assertEquals(111, m.get("from").get("id").asLong());
        assertEquals(222, m.get("old_chat_member").get("user").get("id").asLong());
        assertEquals("member", m.get("old_chat_member").get("status").asText());
        assertEquals("kicked", m.get("new_chat_member").get("status").asText());
        assertEquals(0, m.get("new_chat_member").get("until_date").asInt());
        e.remove("userId");
        assertNull(mapper.map("chat_member", e));
    }
}
