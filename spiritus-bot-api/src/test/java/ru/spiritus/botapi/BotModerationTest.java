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

    /** #752: права Telegram сворачиваются: медиа — «и», other_messages — стикеры/GIF; без independent media/polls/other дают messages. */
    @Test
    void restrictFoldsPermissions() throws Exception {
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222,\"until_date\":1798711200,\"permissions\":{"
                + "\"can_send_messages\":true,\"can_send_photos\":true,\"can_send_videos\":true,\"can_send_audios\":true,"
                + "\"can_send_documents\":true,\"can_send_voice_notes\":true,\"can_send_video_notes\":false,"
                + "\"can_send_polls\":true,\"can_send_other_messages\":false}}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        String c = CALLS.get(0);
        assertTrue(c.startsWith("POST " + BASE + "/restrictions"), c);
        assertTrue(c.contains("\"userId\":\"" + HUMAN + "\"") && c.contains("\"canSendMessages\":true")
                && c.contains("\"canSendMedia\":false") && c.contains("\"canSendPolls\":true")
                && c.contains("\"canSendOther\":false") && c.contains("\"untilDate\":\"2026-12-31T10:00:00Z\""), c);

        // без use_independent_chat_permissions медиа подразумевает право писать; form-значение permissions — JSON-строка
        CALLS.clear();
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222,\"permissions\":\"{\\\"can_send_other_messages\\\":true}\"}")
                .andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("\"canSendMessages\":true") && CALLS.get(0).contains("\"canSendOther\":true")
                && !CALLS.get(0).contains("untilDate"), CALLS.get(0));

        CALLS.clear();
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222,\"use_independent_chat_permissions\":true,"
                + "\"permissions\":{\"can_send_other_messages\":true}}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("\"canSendMessages\":false"), CALLS.get(0));
    }

    @Test
    void restrictValidationAndErrors() throws Exception {
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: permissions is empty"));
        call("restrictChatMember", "{\"chat_id\":333,\"permissions\":{}}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: user_id is empty"));
        assertEquals(0, CALLS.size());
        genericError = "403:not enough rights";
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222,\"permissions\":{}}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: not enough rights to manage the chat"));
        genericError = "400:can't restrict chat owner";
        call("restrictChatMember", "{\"chat_id\":333,\"user_id\":222,\"permissions\":{}}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: can't restrict chat owner"));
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
