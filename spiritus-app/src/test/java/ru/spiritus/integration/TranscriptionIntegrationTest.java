package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.TranscriberPort;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #371: расшифровка голосовых — очередь, результат у вложения, права. Сервис распознавания подменён. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TranscriptionIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @MockitoBean TranscriberPort transcriber;

    private record Auth(String token, String userId) {}

    @BeforeEach void setUp() {
        when(transcriber.enabled()).thenReturn(true);
        when(transcriber.transcribe(any(), any(), any())).thenReturn("привет мир");
    }

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(String t) { return "Bearer " + t; }

    private Auth register(String username) throws Exception {
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private String sendAttachment(Auth from, String chat, MockMultipartFile file, String kind) throws Exception {
        var req = multipart("/api/attachments").file(file).header("Authorization", bearer(from.token()));
        if (kind != null) req = req.param("kind", kind).param("durationSec", "3");
        String att = json(mockMvc.perform(req).andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(from.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"attachmentIds\":[\"" + att + "\"]}"))
                .andExpect(status().isCreated());
        return att;
    }

    private JsonNode transcriptionIn(String chat, Auth a) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages", chat).header("Authorization", bearer(a.token())))
                .andReturn()).get("items").get(0).get("attachments").get(0).get("transcription");
    }

    @Test
    void transcribeVoice() throws Exception {
        mockMvc.perform(get("/api/features")).andExpect(status().isOk()).andExpect(jsonPath("$.transcription").value(true));
        Auth alice = register("tralice"), bob = register("trbob"), eve = register("treve");
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String voice = sendAttachment(alice, chat, new MockMultipartFile("file", "v.ogg", "audio/ogg", "voice".getBytes(StandardCharsets.UTF_8)), "VOICE");

        assertTrue(transcriptionIn(chat, bob).isNull());
        mockMvc.perform(post("/api/attachments/{a}/transcription", voice).header("Authorization", bearer(eve.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/attachments/{a}/transcription", voice).header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk());
        // очередь — ждём готовности
        JsonNode t = null;
        for (int i = 0; i < 50; i++) {
            t = transcriptionIn(chat, alice);
            if (t != null && "DONE".equals(t.path("status").asText())) break;
            Thread.sleep(100);
        }
        assertEquals("DONE", t.path("status").asText());
        assertEquals("привет мир", t.path("text").asText());
        // повтор — готовое, без новой расшифровки
        mockMvc.perform(post("/api/attachments/{a}/transcription", voice).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DONE"));
        verify(transcriber, times(1)).transcribe(any(), any(), any());

        // картинку расшифровать нельзя
        String img = sendAttachment(alice, chat, new MockMultipartFile("file", "p.png", "image/png", "PNG".getBytes(StandardCharsets.UTF_8)), null);
        mockMvc.perform(post("/api/attachments/{a}/transcription", img).header("Authorization", bearer(bob.token())))
                .andExpect(status().isBadRequest());
    }
}
