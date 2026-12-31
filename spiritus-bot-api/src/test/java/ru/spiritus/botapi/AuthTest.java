package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthTest extends AbstractBotApiTest {
    @Test
    void wrongTokenIs401() throws Exception {
        mvc.perform(get("/bot111:WRONG/getMe")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.error_code").value(401))
                .andExpect(jsonPath("$.description").value("Unauthorized"));
    }

    @Test
    void revokedTokenIs401() throws Exception {
        jdbc.update("UPDATE bots SET revoked_at = CURRENT_TIMESTAMP WHERE user_id = ?", BOT);
        mvc.perform(get("/bot" + TOKEN + "/getMe")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.description").value("Unauthorized"));
    }

    @Test
    void unknownMethodWithBadTokenIs401NotFound() throws Exception {
        mvc.perform(get("/bot111:WRONG/nope")).andExpect(status().isUnauthorized());
    }

    @Test
    void hashIsSha256HexLikeBotTokenService() {
        // эталон: sha256("abc")
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", BotStore.hash("abc"));
    }
}
