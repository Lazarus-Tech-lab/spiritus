package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #710: botDescription в UserResponse и ParticipantResponse. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BotDescriptionControllerTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @MockitoSpyBean BotRepository bots;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private Auth register() throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"al" + sfx() + "\",\"displayName\":\"Al\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode b = json(r);
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private User bot(String description) {
        User u = users.save(User.createOfKind(UserKind.BOT, "db" + sfx() + "bot", "Bot", "hash"));
        bots.save(Bot.create(u, null, null, description));
        return u;
    }

    private String direct(Auth a, User other) throws Exception {
        return json(mockMvc.perform(post("/api/chats").header("Authorization", "Bearer " + a.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + other.getId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private JsonNode participant(JsonNode chat, UUID userId) {
        for (JsonNode p : chat.get("participants")) if (p.get("userId").asText().equals(userId.toString())) return p;
        fail("participant not found");
        return null;
    }

    @Test
    void userEndpointReturnsDescriptionOnlyForBotsWithOne() throws Exception {
        Auth alice = register();
        String h = "Bearer " + alice.token();
        User withDesc = bot("Помогаю с погодой");
        User noDesc = bot(null);
        User sys = users.save(User.createOfKind(UserKind.SYSTEM, "sy" + sfx(), "Sys", "hash"));

        mockMvc.perform(get("/api/users/{id}", withDesc.getId()).header("Authorization", h))
                .andExpect(status().isOk()).andExpect(jsonPath("$.botDescription").value("Помогаю с погодой"));
        mockMvc.perform(get("/api/users/{id}", noDesc.getId()).header("Authorization", h))
                .andExpect(jsonPath("$.botDescription").doesNotExist());
        mockMvc.perform(get("/api/users/{id}", sys.getId()).header("Authorization", h))
                .andExpect(jsonPath("$.botDescription").doesNotExist());
        mockMvc.perform(get("/api/users/{id}", alice.userId()).header("Authorization", h))
                .andExpect(jsonPath("$.botDescription").doesNotExist());
    }

    @Test
    void chatListLoadsDescriptionsInOneBatch() throws Exception {
        Auth alice = register();
        User b1 = bot("Первый бот");
        User b2 = bot("Второй бот");
        for (String c : new String[] {direct(alice, b1), direct(alice, b2)}) {
            mockMvc.perform(post("/api/chats/{c}/messages", c).header("Authorization", "Bearer " + alice.token())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}")).andExpect(status().isCreated());
        }

        clearInvocations(bots);
        JsonNode list = json(mockMvc.perform(get("/api/chats").header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk()).andReturn());
        JsonNode items = list.has("items") ? list.get("items") : list;
        int seen = 0;
        for (JsonNode chat : items) {
            for (JsonNode p : chat.get("participants")) {
                String id = p.get("userId").asText();
                if (id.equals(b1.getId().toString())) { assertEquals("Первый бот", p.get("botDescription").asText()); seen++; }
                if (id.equals(b2.getId().toString())) { assertEquals("Второй бот", p.get("botDescription").asText()); seen++; }
                if (id.equals(alice.userId())) assertTrue(p.get("botDescription") == null || p.get("botDescription").isNull());
            }
        }
        assertEquals(2, seen);
        verify(bots, times(1)).findDescriptions(any());
        verify(bots, never()).findByUserId(any());
    }

    @Test
    void chatListWithoutBotsDoesNotQueryDescriptions() throws Exception {
        Auth alice = register();
        Auth bob = register();
        direct(alice, users.findById(UUID.fromString(bob.userId())).orElseThrow());
        clearInvocations(bots);
        mockMvc.perform(get("/api/chats").header("Authorization", "Bearer " + alice.token())).andExpect(status().isOk());
        verify(bots, never()).findDescriptions(any());
    }

    @Test
    void chatDetailHasDescription() throws Exception {
        Auth alice = register();
        User b = bot("Описание");
        String chatId = direct(alice, b);
        JsonNode chat = json(mockMvc.perform(get("/api/chats/{c}", chatId).header("Authorization", "Bearer " + alice.token()))
                .andExpect(status().isOk()).andReturn());
        assertEquals("Описание", participant(chat, b.getId()).get("botDescription").asText());
    }
}
