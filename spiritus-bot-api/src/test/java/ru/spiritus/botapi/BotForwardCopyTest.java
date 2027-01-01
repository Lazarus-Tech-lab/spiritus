package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #735: forwardMessage и copyMessage: оба чата доступны боту, SECRET -> chat not found. */
class BotForwardCopyTest extends AbstractAppStubTest {
    static final UUID SRC_CHAT = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    static final UUID SRC_MSG = UUID.fromString("00000000-0000-0000-0000-0000000000d2");

    private void seedSource(String type) {
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 444, ?, 'Src')", SRC_CHAT, type);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", SRC_CHAT, BOT);
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 5)", SRC_MSG, SRC_CHAT);
    }

    @Test
    void forwardMessageReturnsMessageAndCallsApp() throws Exception {
        seedSource("GROUP");
        call("forwardMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(78)).andExpect(jsonPath("$.result.chat.id").value(333));
        String c = CALLS.get(0);
        assertTrue(c.startsWith("POST /internal/bots/" + BOT + "/messages/forward"), c);
        assertTrue(c.contains("\"fromChatId\":\"" + SRC_CHAT + "\"") && c.contains("\"messageId\":\"" + SRC_MSG + "\""), c);
    }

    @Test
    void copyMessageReturnsOnlyMessageId() throws Exception {
        seedSource("GROUP");
        call("copyMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(77)).andExpect(jsonPath("$.result.chat").doesNotExist());
        assertTrue(CALLS.get(0).contains("\"replaceCaption\":false"), CALLS.get(0));
        assertTrue(!CALLS.get(0).contains("\"caption\""), CALLS.get(0));
    }

    @Test
    void copyMessageCanReplaceCaptionAndMarkup() throws Exception {
        seedSource("GROUP");
        call("copyMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5,\"caption\":\"<b>new</b>\","
                + "\"parse_mode\":\"HTML\",\"reply_markup\":{\"inline_keyboard\":[[{\"text\":\"A\",\"callback_data\":\"a\"}]]}}")
                .andExpect(status().isOk());
        String c = CALLS.get(0);
        assertTrue(c.contains("\"replaceCaption\":true") && c.contains("\"caption\":\"**new**\"") && c.contains("\"replyMarkup\""), c);
        limiter.reset();
        call("copyMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5,\"caption\":\"\"}").andExpect(status().isOk());
        assertTrue(CALLS.get(1).contains("\"replaceCaption\":true") && CALLS.get(1).contains("\"caption\":\"\""), CALLS.get(1));
    }

    @Test
    void secretChatAndForeignChatAreChatNotFound() throws Exception {
        seedSource("SECRET");
        call("forwardMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        call("copyMessage", "{\"chat_id\":444,\"from_chat_id\":333,\"message_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        // бот не участник исходного чата
        jdbc.update("DELETE FROM chat_participants WHERE chat_id = ? AND user_id = ?", SRC_CHAT, BOT);
        jdbc.update("UPDATE chats SET type = 'GROUP' WHERE id = ?", SRC_CHAT);
        call("copyMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        assertEquals(0, CALLS.size());
    }

    @Test
    void unknownMessageIsBadRequest() throws Exception {
        seedSource("GROUP");
        call("forwardMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":99}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message to forward not found"));
    }
}
