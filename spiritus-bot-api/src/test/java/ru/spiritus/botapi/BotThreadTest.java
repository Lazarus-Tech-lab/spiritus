package ru.spiritus.botapi;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #750: message_thread_id в sendMessage, send-методы медиа, sendMediaGroup, sendPoll, copyMessage, forwardMessage. */
class BotThreadTest extends AbstractAppStubTest {
    static final UUID GENERAL = UUID.fromString("00000000-0000-0000-0000-0000000000e1");
    static final UUID TOPIC = UUID.fromString("00000000-0000-0000-0000-0000000000e5");
    static final UUID DELETED = UUID.fromString("00000000-0000-0000-0000-0000000000e7");

    @BeforeEach
    void forum() {
        jdbc.update("UPDATE chats SET type = 'GROUP', is_forum = TRUE, title = 'Forum' WHERE id = ?", CHAT);
        jdbc.update("INSERT INTO chat_topics (id, chat_id, thread_num, is_general) VALUES (?, ?, 1, TRUE)", GENERAL, CHAT);
        jdbc.update("INSERT INTO chat_topics (id, chat_id, thread_num, is_general) VALUES (?, ?, 5, FALSE)", TOPIC, CHAT);
        jdbc.update("INSERT INTO chat_topics (id, chat_id, thread_num, is_general, deleted_at) VALUES (?, ?, 7, FALSE, CURRENT_TIMESTAMP)",
                DELETED, CHAT);
    }

    @Test
    void sendMessageToTopic() throws Exception {
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_thread_id").value(5))
                .andExpect(jsonPath("$.result.is_topic_message").value(true));
        assertTrue(CALLS.get(0).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(0));
    }

    @Test
    void generalHasNoThreadInResponse() throws Exception {
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":1}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_thread_id").doesNotExist())
                .andExpect(jsonPath("$.result.is_topic_message").doesNotExist());
        assertTrue(CALLS.get(0).contains("\"topicId\":\"" + GENERAL + "\""), CALLS.get(0));
    }

    @Test
    void withoutThreadNothingChanges() throws Exception {
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_thread_id").doesNotExist());
        assertTrue(!CALLS.get(0).contains("topicId"), CALLS.get(0));
    }

    @Test
    void unknownOrDeletedThreadIsNotFound() throws Exception {
        for (String num : new String[]{"99", "7"}) {
            limiter.reset();
            call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":" + num + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.description").value("Bad Request: message thread not found"));
        }
        assertTrue(CALLS.isEmpty(), CALLS.toString());
    }

    @Test
    void threadOfAnotherChatIsNotFound() throws Exception {
        UUID other = UUID.fromString("00000000-0000-0000-0000-0000000000c9");
        jdbc.update("INSERT INTO chats (id, tg_num, type, is_forum) VALUES (?, 999, 'GROUP', TRUE)", other);
        jdbc.update("INSERT INTO chat_topics (id, chat_id, thread_num, is_general) VALUES (?, ?, 9, FALSE)", UUID.randomUUID(), other);
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":9}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message thread not found"));
    }

    @Test
    void appErrorsAreTranslated() throws Exception {
        sendError = "400:chat is not a forum";
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message thread not found"));
        limiter.reset();
        sendError = "400:topicId does not belong to this chat";
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message thread not found"));
        limiter.reset();
        sendError = "403:topic is closed";
        call("sendMessage", "{\"chat_id\":333,\"text\":\"hi\",\"message_thread_id\":5}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: TOPIC_CLOSED"));
    }

    @Test
    void sendPhotoPollForwardCopyAndGroupCarryTopic() throws Exception {
        call("sendDocument", "{\"chat_id\":333,\"document\":\"" + KNOWN + "\",\"message_thread_id\":5}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_thread_id").value(5));
        assertTrue(CALLS.get(1).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(1));

        limiter.reset();
        CALLS.clear();
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",\"b\"],\"message_thread_id\":5}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.message_thread_id").value(5))
                .andExpect(jsonPath("$.result.is_topic_message").value(true));
        assertTrue(CALLS.get(0).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(0));

        UUID srcChat = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
        jdbc.update("INSERT INTO chats (id, tg_num, type, title) VALUES (?, 444, 'GROUP', 'Src')", srcChat);
        jdbc.update("INSERT INTO chat_participants (chat_id, user_id) VALUES (?, ?)", srcChat, BOT);
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 5)", UUID.randomUUID(), srcChat);
        limiter.reset();
        CALLS.clear();
        call("forwardMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5,\"message_thread_id\":5}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.message_thread_id").value(5));
        assertTrue(CALLS.get(0).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(0));
        limiter.reset();
        CALLS.clear();
        call("copyMessage", "{\"chat_id\":333,\"from_chat_id\":444,\"message_id\":5,\"message_thread_id\":5}")
                .andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(0));

        limiter.reset();
        CALLS.clear();
        call("sendMediaGroup", "{\"chat_id\":333,\"message_thread_id\":5,\"media\":["
                + "{\"type\":\"photo\",\"media\":\"https://e.com/1.png\"},{\"type\":\"photo\",\"media\":\"https://e.com/2.png\"}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result[0].message_thread_id").value(5))
                .andExpect(jsonPath("$.result[1].is_topic_message").value(true));
        assertTrue(CALLS.get(2).contains("\"topicId\":\"" + TOPIC + "\""), CALLS.get(2));
    }

    @Test
    void getChatReportsForum() throws Exception {
        call("getChat", "{\"chat_id\":333}").andExpect(status().isOk()).andExpect(jsonPath("$.result.is_forum").value(true));
    }
}
