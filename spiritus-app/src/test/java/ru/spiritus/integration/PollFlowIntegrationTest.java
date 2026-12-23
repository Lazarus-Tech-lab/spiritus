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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #327: опросы (один/несколько ответов, анонимные/открытые) и списки задач. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PollFlowIntegrationTest {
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

    private String group(Auth owner, Auth... others) throws Exception {
        StringBuilder ids = new StringBuilder();
        for (Auth a : others) ids.append(ids.length() == 0 ? "" : ",").append('"').append(a.userId()).append('"');
        return json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"g\",\"participantIds\":[" + ids + "]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private JsonNode createPoll(String chatId, Auth a, String body) throws Exception {
        return json(mockMvc.perform(post("/api/chats/{c}/polls", chatId).header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn());
    }

    private JsonNode vote(String chatId, String messageId, Auth a, String... optionIds) throws Exception {
        String ids = String.join(",", java.util.Arrays.stream(optionIds).map(s -> '"' + s + '"').toList());
        return json(mockMvc.perform(put("/api/chats/{c}/messages/{m}/poll/votes", chatId, messageId).header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"optionIds\":[" + ids + "]}"))
                .andExpect(status().isOk()).andReturn());
    }

    @Test
    void singleChoicePollWithCountsAndVoters() throws Exception {
        Auth alice = register("pollalice"), bob = register("pollbob"), carol = register("pollcarol");
        String chat = group(alice, bob, carol);
        JsonNode m = createPoll(chat, alice, "{\"question\":\"Куда идём?\",\"options\":[\"Кино\",\"Парк\",\" \",\"Кафе\"]}");
        assertEquals("Куда идём?", m.get("body").asText());
        JsonNode poll = m.get("poll");
        assertEquals("POLL", poll.get("kind").asText());
        assertEquals(3, poll.get("options").size()); // пустой вариант отброшен
        String mid = m.get("id").asText();
        String kino = poll.get("options").get(0).get("id").asText(), park = poll.get("options").get(1).get("id").asText();

        vote(chat, mid, bob, kino);
        JsonNode after = vote(chat, mid, carol, park).get("poll");
        assertEquals(2, after.get("voters").asLong());
        assertTrue(after.get("options").get(1).get("chosen").asBoolean()); // мой голос
        assertEquals(1, after.get("options").get(0).get("votes").asLong());
        // переголосовать — голос переносится, а не добавляется
        JsonNode re = vote(chat, mid, bob, park).get("poll");
        assertEquals(0, re.get("options").get(0).get("votes").asLong());
        assertEquals(2, re.get("options").get(1).get("votes").asLong());
        // один ответ — не больше одного варианта
        mockMvc.perform(put("/api/chats/{c}/messages/{m}/poll/votes", chat, mid).header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"optionIds\":[\"" + kino + "\",\"" + park + "\"]}"))
                .andExpect(status().isBadRequest());
        // открытый опрос — видно, кто голосовал
        mockMvc.perform(get("/api/chats/{c}/messages/{m}/poll/voters", chat, mid).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].users.length()").value(2));
        // в истории опрос приходит вместе с сообщением (батч)
        mockMvc.perform(get("/api/chats/{c}/messages", chat).header("Authorization", bearer(alice.token())))
                .andExpect(jsonPath("$.items[0].poll.voters").value(2));
        // завершить может только автор; после — голосовать нельзя
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/poll/close", chat, mid).header("Authorization", bearer(bob.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chats/{c}/messages/{m}/poll/close", chat, mid).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.poll.closed").value(true));
        mockMvc.perform(put("/api/chats/{c}/messages/{m}/poll/votes", chat, mid).header("Authorization", bearer(carol.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"optionIds\":[]}"))
                .andExpect(status().isConflict());
    }

    @Test
    void multipleAnonymousPoll() throws Exception {
        Auth alice = register("pollmalice"), bob = register("pollmbob");
        String chat = group(alice, bob);
        JsonNode m = createPoll(chat, alice, "{\"question\":\"Что взять?\",\"options\":[\"Чай\",\"Кофе\",\"Сок\"],\"multiple\":true,\"anonymous\":true}");
        String mid = m.get("id").asText();
        JsonNode o = m.get("poll").get("options");
        JsonNode p = vote(chat, mid, bob, o.get(0).get("id").asText(), o.get(2).get("id").asText()).get("poll");
        assertEquals(1, p.get("voters").asLong());
        assertEquals(1, p.get("options").get(2).get("votes").asLong());
        mockMvc.perform(get("/api/chats/{c}/messages/{m}/poll/voters", chat, mid).header("Authorization", bearer(alice.token())))
                .andExpect(status().isForbidden());
        // отозвать голос
        assertEquals(0, vote(chat, mid, bob).get("poll").get("voters").asLong());
        // одинаковые варианты и один вариант — нельзя
        mockMvc.perform(post("/api/chats/{c}/polls", chat).header("Authorization", bearer(alice.token())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"?\",\"options\":[\"a\",\"a\"]}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/chats/{c}/polls", chat).header("Authorization", bearer(alice.token())).contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"?\",\"options\":[\"a\"]}")).andExpect(status().isBadRequest());
    }

    @Test
    void checklistToggle() throws Exception {
        Auth alice = register("listalice"), bob = register("listbob");
        String chat = group(alice, bob);
        JsonNode m = createPoll(chat, alice, "{\"kind\":\"CHECKLIST\",\"question\":\"Покупки\",\"options\":[\"Хлеб\",\"Молоко\"]}");
        String mid = m.get("id").asText();
        String bread = m.get("poll").get("options").get(0).get("id").asText();
        JsonNode p = json(mockMvc.perform(post("/api/chats/{c}/messages/{m}/poll/options/{o}/toggle", chat, mid, bread)
                        .header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk()).andReturn()).get("poll");
        assertEquals(bob.userId(), p.get("options").get(0).get("doneBy").asText());
        // голосовать в списке нельзя; повторная отметка снимает
        mockMvc.perform(put("/api/chats/{c}/messages/{m}/poll/votes", chat, mid).header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"optionIds\":[]}"))
                .andExpect(status().isBadRequest());
        JsonNode p2 = json(mockMvc.perform(post("/api/chats/{c}/messages/{m}/poll/options/{o}/toggle", chat, mid, bread)
                        .header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andReturn()).get("poll");
        assertTrue(p2.get("options").get(0).get("doneBy").isNull());
    }
}
