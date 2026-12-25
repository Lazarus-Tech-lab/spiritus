package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ru.spiritus.application.port.out.PresencePort;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #334: «сейчас слушаю» — Redis-статус, видимость по правилам фото профиля (#332). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NowPlayingIntegrationTest {
    /** Redis в тестах нет — in-memory замена порта. */
    @TestConfiguration
    static class InMemoryPresence {
        @Bean
        @Primary
        PresencePort inMemoryPresence() {
            return new PresencePort() {
                final Map<UUID, String> music = new ConcurrentHashMap<>();
                final Set<UUID> online = ConcurrentHashMap.newKeySet();
                public void touch(UUID id) { online.add(id); }
                public void delete(UUID id) { online.remove(id); }
                public boolean isOnline(UUID id) { return online.contains(id); }
                public void setMusic(UUID id, String text) { music.put(id, text); }
                public void clearMusic(UUID id) { music.remove(id); }
                public Map<UUID, String> musicAmong(Collection<UUID> ids) {
                    Map<UUID, String> r = new ConcurrentHashMap<>();
                    for (UUID id : ids) if (music.containsKey(id)) r.put(id, music.get(id));
                    return r;
                }
            };
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private record Auth(String token, String userId) {}

    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register(String prefix) throws Exception {
        String username = prefix + UUID.randomUUID().toString().substring(0, 6);
        JsonNode b = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private String nowPlayingSeenBy(String ownerId, Auth viewer) throws Exception {
        JsonNode n = objectMapper.readTree(mockMvc.perform(get("/api/users/{id}", ownerId).header("Authorization", bearer(viewer)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("nowPlaying");
        return n == null || n.isNull() ? null : n.asText();
    }

    private void setPrivacy(Auth owner, String body) throws Exception {
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(owner))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
    }

    @Test
    void nowPlayingLifecycleAndPrivacy() throws Exception {
        Auth alice = register("npa");
        Auth bob = register("npb");
        Auth carol = register("npc");
        assertNull(nowPlayingSeenBy(alice.userId(), bob));

        mockMvc.perform(put("/api/users/me/presence/music").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"artist\":\"Muse\",\"title\":\"Uprising\"}"))
                .andExpect(status().isNoContent());
        assertEquals("Muse — Uprising", nowPlayingSeenBy(alice.userId(), bob));
        assertEquals("Muse — Uprising", nowPlayingSeenBy(alice.userId(), alice));

        // пустой трек — ошибка валидации
        mockMvc.perform(put("/api/users/me/presence/music").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"artist\":\"Muse\",\"title\":\"\"}"))
                .andExpect(status().isBadRequest());

        // «никто» — скрыто от всех, кроме себя
        setPrivacy(alice, "{\"visibility\":\"NOBODY\"}");
        assertNull(nowPlayingSeenBy(alice.userId(), bob));
        assertEquals("Muse — Uprising", nowPlayingSeenBy(alice.userId(), alice));

        // «никто, кроме Кэрол»
        setPrivacy(alice, "{\"visibility\":\"NOBODY\",\"allowUserIds\":[\"" + carol.userId() + "\"]}");
        assertEquals("Muse — Uprising", nowPlayingSeenBy(alice.userId(), carol));
        assertNull(nowPlayingSeenBy(alice.userId(), bob));

        // «все, кроме Боба»
        setPrivacy(alice, "{\"visibility\":\"EVERYBODY\",\"denyUserIds\":[\"" + bob.userId() + "\"]}");
        assertNull(nowPlayingSeenBy(alice.userId(), bob));
        assertEquals("Muse — Uprising", nowPlayingSeenBy(alice.userId(), carol));

        // DELETE снимает статус
        mockMvc.perform(delete("/api/users/me/presence/music").header("Authorization", bearer(alice))).andExpect(status().isNoContent());
        assertNull(nowPlayingSeenBy(alice.userId(), carol));
        assertNull(nowPlayingSeenBy(alice.userId(), alice));
    }

    /** nowPlaying участника alice в ответе GET /api/chats/{id} глазами bob (путь ApiMapper → ParticipantResponse). */
    private String participantNowPlaying(String chatId, Auth viewer, String ownerId) throws Exception {
        JsonNode chat = objectMapper.readTree(mockMvc.perform(get("/api/chats/{id}", chatId).header("Authorization", bearer(viewer)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode p : chat.get("participants")) {
            if (ownerId.equals(p.get("userId").asText())) {
                JsonNode n = p.get("nowPlaying");
                return n == null || n.isNull() ? null : n.asText();
            }
        }
        throw new AssertionError("participant not found");
    }

    /** #573: приватность на пути участника чата (шапка DIRECT-чата), не только GET /users/{id}. */
    @Test
    void nowPlayingPrivacyOnParticipantPath() throws Exception {
        Auth alice = register("npa");
        Auth bob = register("npb");
        String chatId = objectMapper.readTree(mockMvc.perform(post("/api/chats").header("Authorization", bearer(bob))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + alice.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(put("/api/users/me/presence/music").header("Authorization", bearer(alice))
                .contentType(MediaType.APPLICATION_JSON).content("{\"artist\":\"Muse\",\"title\":\"Uprising\"}"))
                .andExpect(status().isNoContent());
        assertEquals("Muse — Uprising", participantNowPlaying(chatId, bob, alice.userId()));

        setPrivacy(alice, "{\"visibility\":\"NOBODY\"}");
        assertNull(participantNowPlaying(chatId, bob, alice.userId()));
        assertEquals("Muse — Uprising", participantNowPlaying(chatId, alice, alice.userId()));

        setPrivacy(alice, "{\"visibility\":\"EVERYBODY\",\"denyUserIds\":[\"" + bob.userId() + "\"]}");
        assertNull(participantNowPlaying(chatId, bob, alice.userId()));

        setPrivacy(alice, "{\"visibility\":\"EVERYBODY\"}");
        mockMvc.perform(delete("/api/users/me/presence/music").header("Authorization", bearer(alice))).andExpect(status().isNoContent());
        assertNull(participantNowPlaying(chatId, bob, alice.userId()));
    }
}
