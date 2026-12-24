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
import ru.spiritus.application.service.ScheduledMessageService;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #26 (B13): отложенные сообщения — CRUD, отправка планировщиком от имени автора, идемпотентность. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScheduledMessageIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ScheduledMessageService scheduled;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(String t) { return "Bearer " + t; }

    private Auth register(String username) throws Exception {
        JsonNode body = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(body.get("accessToken").asText(), body.get("id").asText());
    }

    private String direct(Auth a, Auth b) throws Exception {
        return json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(a.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private JsonNode schedule(Auth a, String chat, String body, Instant at) throws Exception {
        return json(mockMvc.perform(post("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + body + "\",\"sendAt\":\"" + at + "\"}"))
                .andExpect(status().isCreated()).andReturn());
    }

    private int messageCount(Auth a, String chat) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages", chat).header("Authorization", bearer(a.token())))
                .andExpect(status().isOk()).andReturn()).get("items").size();
    }

    @Test
    void scheduledMessageIsSentOnceByAuthor() throws Exception {
        Auth alice = register("schalice"), bob = register("schbob");
        String chat = direct(alice, bob);
        Instant at = Instant.now().plus(Duration.ofHours(1));
        JsonNode created = schedule(alice, chat, "позже", at);
        String id = created.get("id").asText();
        assertEquals("PENDING", created.get("status").asText());

        // в списке только у автора
        assertEquals(1, json(mockMvc.perform(get("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andReturn()).size());
        assertEquals(0, json(mockMvc.perform(get("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk()).andReturn()).size());

        // до срока — ничего не уходит
        assertEquals(0, scheduled.dispatchDue(Instant.now()));
        assertEquals(0, messageCount(bob, chat));

        // чужой не меняет и не отменяет
        mockMvc.perform(delete("/api/chats/{c}/scheduled-messages/{id}", chat, id).header("Authorization", bearer(bob.token())))
                .andExpect(status().isNotFound());

        // перенос на более раннее время и отправка
        mockMvc.perform(patch("/api/chats/{c}/scheduled-messages/{id}", chat, id).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"правка\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.body").value("правка"));
        assertEquals(1, scheduled.dispatchDue(at.plusSeconds(1)));
        assertEquals(1, messageCount(bob, chat));
        // повтор не создаёт дубль
        assertEquals(0, scheduled.dispatchDue(at.plusSeconds(60)));
        assertEquals(1, messageCount(bob, chat));

        // отправленное нельзя ни менять, ни отменять; в списке его уже нет
        mockMvc.perform(delete("/api/chats/{c}/scheduled-messages/{id}", chat, id).header("Authorization", bearer(alice.token())))
                .andExpect(status().isConflict());
        assertEquals(0, json(mockMvc.perform(get("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andReturn()).size());
    }

    @Test
    void cancelledIsNotSentAndValidation() throws Exception {
        Auth alice = register("schcalice"), bob = register("schcbob");
        String chat = direct(alice, bob);
        Instant at = Instant.now().plus(Duration.ofMinutes(10));
        String id = schedule(alice, chat, "отмена", at).get("id").asText();
        mockMvc.perform(delete("/api/chats/{c}/scheduled-messages/{id}", chat, id).header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        assertEquals(0, scheduled.dispatchDue(at.plusSeconds(5)));
        assertEquals(0, messageCount(bob, chat));

        // время в прошлом / дальше года → 400; чужой чат → 403
        mockMvc.perform(post("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"x\",\"sendAt\":\"" + Instant.now().minusSeconds(60) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"x\",\"sendAt\":\"" + Instant.now().plus(Duration.ofDays(400)) + "\"}"))
                .andExpect(status().isBadRequest());
        Auth eve = register("schceve");
        mockMvc.perform(post("/api/chats/{c}/scheduled-messages", chat).header("Authorization", bearer(eve.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\",\"sendAt\":\"" + at + "\"}"))
                .andExpect(status().isForbidden());
    }
}
