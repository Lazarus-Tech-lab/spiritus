package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #749: setMessageReaction. */
class BotReactionTest extends AbstractAppStubTest {
    static final UUID MSG = UUID.fromString("00000000-0000-0000-0000-0000000000d8");

    private void seedMessage() {
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 5)", MSG, CHAT);
    }

    @Test
    void setsEmojiReaction() throws Exception {
        seedMessage();
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[{\"type\":\"emoji\",\"emoji\":\"👍\"}],"
                + "\"is_big\":true}").andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        String c = CALLS.get(0);
        assertTrue(c.startsWith("PUT /internal/bots/" + BOT + "/messages/" + MSG + "/reaction"), c);
        assertTrue(c.contains("\"emoji\":\"\\uD83D\\uDC4D\"") || c.contains("\"emoji\":\"👍\""), c);
    }

    @Test
    void emptyOrMissingReactionRemoves() throws Exception {
        seedMessage();
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[]}").andExpect(status().isOk());
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5}").andExpect(status().isOk());
        assertEquals(2, CALLS.size());
        assertTrue(CALLS.get(0).startsWith("DELETE /internal/bots/" + BOT + "/messages/" + MSG + "/reaction?chatId=" + CHAT), CALLS.get(0));
    }

    @Test
    void invalidReactionsAreBadRequest() throws Exception {
        seedMessage();
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[{\"type\":\"emoji\",\"emoji\":\"a\"},"
                + "{\"type\":\"emoji\",\"emoji\":\"b\"}]}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: REACTION_INVALID"));
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[{\"type\":\"custom_emoji\",\"custom_emoji_id\":\"1\"}]}")
                .andExpect(status().isBadRequest());
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[{\"type\":\"paid\"}]}")
                .andExpect(status().isBadRequest());
        call("setMessageReaction", "{\"chat_id\":333,\"message_id\":77,\"reaction\":[]}").andExpect(status().isBadRequest());
        assertEquals(0, CALLS.size());
    }

    @Test
    void reactionsAreNotLimitedPerChat() throws Exception {
        seedMessage();
        for (int i = 0; i < 3; i++) {
            call("setMessageReaction", "{\"chat_id\":333,\"message_id\":5,\"reaction\":[]}").andExpect(status().isOk());
        }
    }
}
