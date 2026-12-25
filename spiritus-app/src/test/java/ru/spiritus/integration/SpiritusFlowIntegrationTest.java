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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SpiritusFlowIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String register(String username, String displayName) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + displayName + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String cookie = r.getResponse().getHeader("Set-Cookie");
        assertNotNull(cookie);
        assertTrue(cookie.contains("refreshToken="));
        assertTrue(cookie.contains("HttpOnly"));
        return json(r).get("accessToken").asText();
    }

    private String bearer(String token) { return "Bearer " + token; }

    @Test
    void fullMessengerFlow() throws Exception {
        // --- auth ---
        String aliceToken = register("alice", "Alice");
        String bobToken = register("bob", "Bob");

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"displayName\":\"Alice2\",\"password\":\"password123\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("err_conflict"));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"wrong-pass\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("err_unauthorized"));

        mockMvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("err_unauthorized"));

        mockMvc.perform(get("/api/users/me").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"\",\"displayName\":\"X\",\"password\":\"password123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("err_validation"));

        // --- direct chat (idempotent) ---
        String bobId = json(mockMvc.perform(get("/api/users/me").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk()).andReturn()).get("id").asText();

        MvcResult chat1 = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bobId + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.participants.length()").value(2))
                .andReturn();
        String chatId = json(chat1).get("id").asText();

        MvcResult chat2 = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bobId + "\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        assertEquals(chatId, json(chat2).get("id").asText(), "DIRECT chat must be idempotent by pair");

        // --- attachment + message ---
        MockMultipartFile file = new MockMultipartFile("file", "hello.txt", "text/plain",
                "hello file".getBytes(StandardCharsets.UTF_8));
        MvcResult upload = mockMvc.perform(multipart("/api/attachments")
                        .file(file).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.storageKey").doesNotExist())
                .andReturn();
        String attachmentId = json(upload).get("id").asText();

        MvcResult sent = mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hello bob\",\"attachmentIds\":[\"" + attachmentId + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value("hello bob"))
                .andExpect(jsonPath("$.attachments[0].id").value(attachmentId))
                .andReturn();
        String messageId = json(sent).get("id").asText();

        // bob reads history and attachment content
        mockMvc.perform(get("/api/chats/{chatId}/messages", chatId).header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("hello bob"));

        mockMvc.perform(get("/api/attachments/{id}/content", attachmentId).header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(content().string("hello file"));

        // bob unread count then mark read
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].lastMessage.body").value("hello bob"));

        mockMvc.perform(post("/api/chats/{chatId}/read", chatId)
                        .header("Authorization", bearer(bobToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unreadCount").value(0));

        // --- edit / delete own, forbidden for other ---
        mockMvc.perform(patch("/api/chats/{chatId}/messages/{messageId}", chatId, messageId)
                        .header("Authorization", bearer(bobToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hacked\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("err_forbidden"));

        mockMvc.perform(patch("/api/chats/{chatId}/messages/{messageId}", chatId, messageId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"edited\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.body").value("edited"));

        mockMvc.perform(delete("/api/chats/{chatId}/messages/{messageId}", chatId, messageId)
                        .header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));

        // #262: удалённое сообщение не попадает в превью ленты — видно предыдущее неудалённое.
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"first\"}"))
                .andExpect(status().isCreated());
        String secondId = json(mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"second\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(delete("/api/chats/{chatId}/messages/{messageId}", chatId, secondId)
                        .header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == '" + chatId + "')].lastMessage.body").value(org.hamcrest.Matchers.contains("first")));
        mockMvc.perform(get("/api/chats/{chatId}", chatId).header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastMessage.body").value("first"));

        // --- group chat + participants (owner only) ---
        String carolToken = register("carol", "Carol");

        MvcResult group = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"team\",\"participantIds\":[\"" + bobId + "\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        String groupId = json(group).get("id").asText();
        String carolId = json(mockMvc.perform(get("/api/users/me").header("Authorization", bearer(carolToken)))
                .andExpect(status().isOk()).andReturn()).get("id").asText();

        // carol is not a participant yet: posting -> 403
        mockMvc.perform(post("/api/chats/{chatId}/messages", groupId)
                        .header("Authorization", bearer(carolToken))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"intruder\"}"))
                .andExpect(status().isForbidden());

        // bob (MEMBER) cannot add participants
        mockMvc.perform(post("/api/chats/{chatId}/participants", groupId)
                        .header("Authorization", bearer(bobToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + carolId + "\"}"))
                .andExpect(status().isForbidden());

        // alice (OWNER) can invite (#53): участник не добавляется сразу, приглашение уходит в личку
        mockMvc.perform(post("/api/chats/{chatId}/participants", groupId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + carolId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participants.length()").value(2));

        // cursor pagination on chats list
        mockMvc.perform(get("/api/chats").param("limit", "1").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.nextCursor").isNotEmpty());
    }

    @Test
    void profileFeaturesFlow() throws Exception {
        String aliceToken = register("profalice", "Prof Alice");
        String bobToken = register("profbob", "Prof Bob");
        String aliceId = json(mockMvc.perform(get("/api/users/me").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk()).andReturn()).get("id").asText();

        // statusText: trim при сохранении
        mockMvc.perform(patch("/api/users/me")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statusText\":\"  busy  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusText").value("busy"))
                .andExpect(jsonPath("$.avatarUrl").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.online").isBoolean())
                .andExpect(jsonPath("$.lastSeenAt").value(org.hamcrest.Matchers.nullValue()));

        // HTML-разметка и пустой displayName -> 400 err_validation
        mockMvc.perform(patch("/api/users/me")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statusText\":\"<script>x</script>\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("err_validation"));
        mockMvc.perform(patch("/api/users/me")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"  \"}"))
                .andExpect(status().isBadRequest());

        // статус длиннее 255 после trim -> 400
        mockMvc.perform(patch("/api/users/me")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statusText\":\"" + "x".repeat(256) + "\"}"))
                .andExpect(status().isBadRequest());

        // аватарка: только JPEG/PNG/WebP
        MockMultipartFile wrongType = new MockMultipartFile("file", "a.txt", "text/plain",
                "nope".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/users/me/avatar")
                        .file(wrongType).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("err_validation"));

        MockMultipartFile png = new MockMultipartFile("file", "a.png", "image/png",
                "PNGDATA".getBytes(StandardCharsets.UTF_8));
        String firstUrl = json(mockMvc.perform(multipart("/api/users/me/avatar")
                        .file(png).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(org.hamcrest.Matchers.startsWith("/api/public/avatars/" + aliceId + "/photos/")))
                .andExpect(jsonPath("$.avatarStorageKey").doesNotExist())
                .andReturn()).get("avatarUrl").asText();
        mockMvc.perform(get(firstUrl)).andExpect(status().isOk()).andExpect(content().string("PNGDATA"));

        // #331: вторая аватарка — первая остаётся в истории
        MockMultipartFile png2 = new MockMultipartFile("file", "b.png", "image/png", "PNG2".getBytes(StandardCharsets.UTF_8));
        String secondUrl = json(mockMvc.perform(multipart("/api/users/me/avatar")
                        .file(png2).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk()).andReturn()).get("avatarUrl").asText();
        assertNotEquals(firstUrl, secondUrl);
        mockMvc.perform(get("/api/users/{id}/photos", aliceId).header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].url").value(secondUrl))
                .andExpect(jsonPath("$[1].url").value(firstUrl));
        mockMvc.perform(get(firstUrl)).andExpect(status().isOk()).andExpect(content().string("PNGDATA"));
        String firstId = firstUrl.substring(firstUrl.lastIndexOf('/') + 1);
        // снова основной — первая; чужое фото не трогается
        mockMvc.perform(put("/api/users/me/photos/{id}/main", firstId).header("Authorization", bearer(bobToken)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/users/me/photos/{id}/main", firstId).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(firstUrl));
        // удаление текущего — основной становится вторая, история из одного фото
        mockMvc.perform(delete("/api/users/me/photos/{id}", firstId).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(secondUrl));
        mockMvc.perform(get(firstUrl)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/users/{id}/photos", aliceId).header("Authorization", bearer(aliceToken)))
                .andExpect(jsonPath("$.length()").value(1));
        final String aliceAvatarUrl = secondUrl;

        // публичная отдача без токена (старая ссылка — текущее фото)
        mockMvc.perform(get("/api/public/avatars/{userId}", aliceId))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().string("PNG2"));

        // поиск по @nickname: боб находит алису, алиса себя не находит
        mockMvc.perform(get("/api/users/search").param("q", "@profa")
                        .header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("profalice"))
                .andExpect(jsonPath("$[0].statusText").value("busy"))
                .andExpect(jsonPath("$[0].avatarUrl").value(aliceAvatarUrl));
        mockMvc.perform(get("/api/users/search").param("q", "profa")
                        .header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/users/search")
                        .header("Authorization", bearer(bobToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("err_validation"));

        // пустая строка очищает статус
        mockMvc.perform(patch("/api/users/me")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statusText\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.statusText").value(org.hamcrest.Matchers.nullValue()));

        // участники чата обогащены профилем
        String bobId = json(mockMvc.perform(get("/api/users/me").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk()).andReturn()).get("id").asText();
        MvcResult createdChat = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bobId + "\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode participants = json(createdChat).get("participants");
        assertEquals(2, participants.size());
        for (JsonNode participant : participants) {
            assertTrue(participant.has("username"), "participant enriched with username");
            assertTrue(participant.has("avatarUrl"), "participant enriched with avatarUrl");
            assertTrue(participant.has("statusText"), "participant enriched with statusText");
            assertTrue(participant.get("online").isBoolean(), "participant enriched with online");
        }
        boolean aliceAvatarFound = false;
        for (JsonNode participant : participants) {
            if (aliceId.equals(participant.get("userId").asText())) {
                aliceAvatarFound = aliceAvatarUrl.equals(participant.get("avatarUrl").asText());
            }
        }
        assertTrue(aliceAvatarFound, "alice participant carries her public avatarUrl");

        // удаление аватарки -> публичный GET даёт 404
        mockMvc.perform(delete("/api/users/me/avatar").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value(org.hamcrest.Matchers.nullValue()));
        mockMvc.perform(get("/api/public/avatars/{userId}", aliceId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("err_not_found"));
    }

    @Test
    void emptyDirectChatHiddenFromList() throws Exception {
        // (#57) пустой DIRECT-чат не появляется в списке, пока не отправлено первое сообщение
        String aliceToken = register("empty_alice", "Empty Alice");
        String bobToken = register("empty_bob", "Empty Bob");
        String bobId = json(mockMvc.perform(get("/api/users/me").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk()).andReturn()).get("id").asText();

        // при регистрации создаётся SELF-чат — в списке он уже есть (1 элемент)
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        // создать DIRECT — DIRECT-чат не должен появиться в списке
        MvcResult created = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bobId + "\"]}"))
                .andExpect(status().isCreated())
                .andReturn();
        String chatId = json(created).get("id").asText();

        mockMvc.perform(get("/api/chats").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        // открыть пустой чат по id — можно
        mockMvc.perform(get("/api/chats/{chatId}", chatId).header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk());

        // отправить сообщение — DIRECT-чат появляется в списке у обоих
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(aliceToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"hi bob\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/chats").header("Authorization", bearer(aliceToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2));

        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2));
    }
}
