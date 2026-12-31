package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GetMeTest extends AbstractBotApiTest {
    @Test
    void returnsBotUser() throws Exception {
        mvc.perform(get("/bot" + TOKEN + "/getMe")).andExpect(status().isOk())
                .andExpect(jsonPath("$.result.id").value(111))
                .andExpect(jsonPath("$.result.is_bot").value(true))
                .andExpect(jsonPath("$.result.first_name").value("Test Bot"))
                .andExpect(jsonPath("$.result.username").value("testbot"))
                .andExpect(jsonPath("$.result.can_join_groups").value(true))
                .andExpect(jsonPath("$.result.can_read_all_group_messages").value(true)) // privacy_mode = false
                .andExpect(jsonPath("$.result.supports_inline_queries").value(true));
    }

    @Test
    void privacyModeAndInlineFlagsAreReflected() throws Exception {
        jdbc.update("UPDATE bots SET privacy_mode = TRUE, inline_enabled = FALSE, can_join_groups = FALSE");
        mvc.perform(get("/bot" + TOKEN + "/getMe"))
                .andExpect(jsonPath("$.result.can_join_groups").value(false))
                .andExpect(jsonPath("$.result.can_read_all_group_messages").value(false))
                .andExpect(jsonPath("$.result.supports_inline_queries").value(false));
    }
}
