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
}
