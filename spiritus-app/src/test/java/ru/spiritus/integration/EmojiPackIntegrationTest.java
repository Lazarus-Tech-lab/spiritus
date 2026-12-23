package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #319: паки своих смайликов — вид EMOJI. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EmojiPackIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void emojiPackKind() throws Exception {
        JsonNode auth = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"emojiowner\",\"displayName\":\"E\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String bearer = "Bearer " + auth.get("accessToken").asText();
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Мои смайлы\",\"kind\":\"EMOJI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("EMOJI"));
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Стикеры\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("STICKER"));
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"kind\":\"GIF\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/users/me/sticker-packs").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'EMOJI')]").exists());
    }
}
