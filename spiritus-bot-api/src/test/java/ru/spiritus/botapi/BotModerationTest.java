package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #748: banChatMember, unbanChatMember, pinChatMessage, unpinChatMessage, unpinAllChatMessages. */
class BotModerationTest extends AbstractAppStubTest {
    private static final String BASE = "/internal/bots/" + BOT + "/chats/" + CHAT;

    @Test
    void banPassesUserAndUntilDate() throws Exception {
        call("banChatMember", "{\"chat_id\":333,\"user_id\":222,\"until_date\":1798711200,\"revoke_messages\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        String c = CALLS.get(0);
        assertTrue(c.startsWith("POST " + BASE + "/bans"), c);
        assertTrue(c.contains("\"userId\":\"" + HUMAN + "\"") && c.contains("\"untilDate\":\"2026-12-31T10:00:00Z\""), c);

        CALLS.clear();
        call("banChatMember", "{\"chat_id\":333,\"user_id\":222,\"until_date\":0}").andExpect(status().isOk());
        assertFalse(CALLS.get(0).contains("untilDate"), CALLS.get(0));
    }

    @Test
    void unbanPassesOnlyIfBanned() throws Exception {
        call("unbanChatMember", "{\"chat_id\":333,\"user_id\":222,\"only_if_banned\":true}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).startsWith("DELETE " + BASE + "/bans/" + HUMAN + "?onlyIfBanned=true"), CALLS.get(0));
        CALLS.clear();
        call("unbanChatMember", "{\"chat_id\":333,\"user_id\":222}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("onlyIfBanned=false"), CALLS.get(0));
    }

    @Test
    void pinAndUnpin() throws Exception {
        call("pinChatMessage", "{\"chat_id\":333,\"message_id\":5,\"disable_notification\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        assertTrue(CALLS.get(0).startsWith("PUT " + BASE + "/pin"), CALLS.get(0));
        assertTrue(CALLS.get(0).contains("\"chatSeq\":5"), CALLS.get(0));

        CALLS.clear();
        call("unpinChatMessage", "{\"chat_id\":333,\"message_id\":5}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).startsWith("DELETE " + BASE + "/pin?chatSeq=5"), CALLS.get(0));
        CALLS.clear();
        call("unpinChatMessage", "{\"chat_id\":333}").andExpect(status().isOk());
        assertEquals("DELETE " + BASE + "/pin ", CALLS.get(0));
        CALLS.clear();
        call("unpinAllChatMessages", "{\"chat_id\":333,\"message_id\":5}").andExpect(status().isOk());
        assertEquals("DELETE " + BASE + "/pin ", CALLS.get(0));
    }

    @Test
    void validationErrorsDoNotReachApp() throws Exception {
        call("banChatMember", "{\"chat_id\":333}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: user_id is empty"));
        call("banChatMember", "{\"chat_id\":333,\"user_id\":999}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: user not found"));
        call("banChatMember", "{\"chat_id\":12345,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
        call("pinChatMessage", "{\"chat_id\":333}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: message_id is empty"));
        assertEquals(0, CALLS.size());
    }

    @Test
    void appErrorsBecomeTelegramErrors() throws Exception {
        genericError = "403:not enough rights";
        call("banChatMember", "{\"chat_id\":333,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: not enough rights to manage the chat"));
        call("pinChatMessage", "{\"chat_id\":333,\"message_id\":5}").andExpect(status().isBadRequest());
        genericError = "400:can't remove chat owner";
        call("banChatMember", "{\"chat_id\":333,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: can't remove chat owner"));
        genericError = "404:chat";
        call("unbanChatMember", "{\"chat_id\":333,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: chat not found"));
    }
}
