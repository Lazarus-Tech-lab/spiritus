package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #351: прослушивание голосовых — синхронно у слушателя на всех устройствах и видно отправителю. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class VoiceListenIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(String t) { return "Bearer " + t; }

    private Auth register(String username) throws Exception {
        JsonNode body = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(body.get("accessToken").asText(), body.get("id").asText());
    }

    private JsonNode voiceIn(String chatId, String token) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages", chatId).header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn()).get("items").get(0).get("attachments").get(0);
    }

    @Test
    void listenedIsSyncedAndVisibleToSender() throws Exception {
        Auth alice = register("vlalice"), bob = register("vlbob"), carol = register("vlcarol");
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        MockMultipartFile voice = new MockMultipartFile("file", "v.ogg", "audio/ogg", "voice".getBytes(StandardCharsets.UTF_8));
        String att = json(mockMvc.perform(multipart("/api/attachments").file(voice).param("kind", "VOICE").param("durationSec", "7")
                        .header("Authorization", bearer(alice.token())))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attachmentIds\":[\"" + att + "\"]}"))
                .andExpect(status().isCreated());

        JsonNode forBob = voiceIn(chat, bob.token());
        assertFalse(forBob.get("listenedByMe").asBoolean());
        assertFalse(forBob.get("listened").asBoolean());

        // чужой не отмечает; своё — без изменений
        mockMvc.perform(post("/api/attachments/{a}/listened", att).header("Authorization", bearer(carol.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/attachments/{a}/listened", att).header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        assertFalse(voiceIn(chat, alice.token()).get("listened").asBoolean());

        // Боб прослушал — видит у себя (любое устройство), Алиса видит, что прослушано
        mockMvc.perform(post("/api/attachments/{a}/listened", att).header("Authorization", bearer(bob.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/attachments/{a}/listened", att).header("Authorization", bearer(bob.token())))
                .andExpect(status().isNoContent()); // повтор — без ошибок
        assertTrue(voiceIn(chat, bob.token()).get("listenedByMe").asBoolean());
        JsonNode forAlice = voiceIn(chat, alice.token());
        assertTrue(forAlice.get("listened").asBoolean());
        assertFalse(forAlice.get("listenedByMe").asBoolean());
    }

    @Test
    void onlyVoiceAndVideoNotes() throws Exception {
        Auth alice = register("vlimgalice"), bob = register("vlimgbob");
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        MockMultipartFile img = new MockMultipartFile("file", "p.png", "image/png", "PNG".getBytes(StandardCharsets.UTF_8));
        String att = json(mockMvc.perform(multipart("/api/attachments").file(img).header("Authorization", bearer(alice.token())))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attachmentIds\":[\"" + att + "\"]}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/attachments/{a}/listened", att).header("Authorization", bearer(bob.token())))
                .andExpect(status().isBadRequest());
        assertTrue(voiceIn(chat, bob.token()).get("listened").isNull());
    }
}
