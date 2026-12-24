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
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #465: «Кто может мне звонить» — EVERYONE / CONTACTS (по умолчанию) / NOBODY. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CallPrivacyIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register(String prefix) throws Exception {
        String username = prefix + UUID.randomUUID().toString().substring(0, 6);
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private void setMode(Auth a, String mode) throws Exception {
        mockMvc.perform(put("/api/users/me/privacy/calls").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"" + mode + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value(mode));
    }

    private int call(Auth caller, String chatId) throws Exception {
        return mockMvc.perform(post("/api/calls").header("Authorization", bearer(caller)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"chatId\":\"" + chatId + "\"}")).andReturn().getResponse().getStatus();
    }

    private void hangupActive(Auth a) throws Exception {
        MvcResult r = mockMvc.perform(get("/api/calls/active").header("Authorization", bearer(a))).andReturn();
        if (r.getResponse().getStatus() == 200) {
            mockMvc.perform(post("/api/calls/{id}/hangup", json(r).get("id").asText()).header("Authorization", bearer(a)))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void privacyModesGateCalls() throws Exception {
        Auth alice = register("pa");
        Auth bob = register("pb");
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}")).andReturn()).get("id").asText();

        // по умолчанию CONTACTS
        mockMvc.perform(get("/api/users/me/privacy/calls").header("Authorization", bearer(bob)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.mode").value("CONTACTS"));
        MvcResult denied = mockMvc.perform(post("/api/calls").header("Authorization", bearer(alice)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"chatId\":\"" + chat + "\"}")).andReturn();
        assertEquals(403, denied.getResponse().getStatus());
        assertEquals("err_call_privacy", json(denied).get("code").asText());
        mockMvc.perform(get("/api/calls/active").header("Authorization", bearer(bob))).andExpect(status().isNoContent()); // звонок не создан

        // bob добавил alice в контакты -> CONTACTS пускает (в обратную сторону — нет)
        mockMvc.perform(put("/api/users/{id}/contact", alice.userId()).header("Authorization", bearer(bob))).andExpect(status().isNoContent());
        assertEquals(201, call(alice, chat));
        hangupActive(alice);
        setMode(alice, "CONTACTS");
        assertEquals(403, call(bob, chat), "alice не добавляла bob в контакты");

        // NOBODY — даже контакту
        setMode(bob, "NOBODY");
        assertEquals(403, call(alice, chat));
        // EVERYONE — всем
        setMode(bob, "EVERYONE");
        assertEquals(201, call(alice, chat));
        hangupActive(alice);

        mockMvc.perform(put("/api/users/me/privacy/calls").header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest());
    }
}
