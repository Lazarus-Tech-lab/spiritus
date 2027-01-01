package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #749: sendPoll / stopPoll. */
class BotPollTest extends AbstractAppStubTest {
    static final UUID POLL_MSG = UUID.fromString("00000000-0000-0000-0000-0000000000d7");

    @Test
    void sendPollReturnsMessageWithPoll() throws Exception {
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",{\"text\":\"b\"}]}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(60))
                .andExpect(jsonPath("$.result.poll.question").value("Q"))
                .andExpect(jsonPath("$.result.poll.options.length()").value(2))
                .andExpect(jsonPath("$.result.poll.options[0].voter_count").value(0))
                .andExpect(jsonPath("$.result.poll.total_voter_count").value(0))
                .andExpect(jsonPath("$.result.poll.is_closed").value(false))
                .andExpect(jsonPath("$.result.poll.is_anonymous").value(true))
                .andExpect(jsonPath("$.result.poll.type").value("regular"))
                .andExpect(jsonPath("$.result.poll.allows_multiple_answers").value(false));
        String c = CALLS.get(0);
        assertTrue(c.startsWith("POST /internal/bots/" + BOT + "/polls"), c);
        assertTrue(c.contains("\"anonymous\":true") && c.contains("\"options\":[\"a\",\"b\"]"), c);
    }

    @Test
    void sendPollPassesFlags() throws Exception {
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",\"b\"],\"is_anonymous\":false,"
                + "\"allows_multiple_answers\":true}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("\"anonymous\":false") && CALLS.get(0).contains("\"multiple\":true"), CALLS.get(0));
    }

    @Test
    void invalidPollsAreBadRequest() throws Exception {
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\"]}").andExpect(status().isBadRequest());
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 13; i++) many.append(i == 0 ? "" : ",").append("\"o").append(i).append("\"");
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":" + many + "]}").andExpect(status().isBadRequest());
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",\"b\"],\"type\":\"quiz\"}")
                .andExpect(status().isBadRequest());
        call("sendPoll", "{\"chat_id\":333,\"options\":[\"a\",\"b\"]}").andExpect(status().isBadRequest());
        assertEquals(0, CALLS.size());
    }

    @Test
    void stopPollReturnsClosedPoll() throws Exception {
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 60)", POLL_MSG, CHAT);
        call("stopPoll", "{\"chat_id\":333,\"message_id\":60}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.is_closed").value(true))
                .andExpect(jsonPath("$.result.question").value("Q"));
        assertTrue(CALLS.get(0).startsWith("POST /internal/bots/" + BOT + "/messages/" + POLL_MSG + "/poll/close?chatId=" + CHAT),
                CALLS.get(0));
    }

    @Test
    void stopForeignPollIsCantBeStopped() throws Exception {
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 60)", POLL_MSG, CHAT);
        pollStopError = true;
        call("stopPoll", "{\"chat_id\":333,\"message_id\":60}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message can't be stopped"));
        call("stopPoll", "{\"chat_id\":333,\"message_id\":999}").andExpect(status().isBadRequest());
    }

    @Test
    void sendPollIsRateLimitedInPrivateChat() throws Exception {
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",\"b\"]}").andExpect(status().isOk());
        call("sendPoll", "{\"chat_id\":333,\"question\":\"Q\",\"options\":[\"a\",\"b\"]}").andExpect(status().isTooManyRequests());
    }
}
