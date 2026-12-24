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

/** #504: контакты — добавить/удалить/список/inContacts/ошибки. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserContactsIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private Auth register(String username) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode b = json(r);
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private boolean inContacts(Auth viewer, String userId) throws Exception {
        return json(mockMvc.perform(get("/api/users/{id}", userId).header("Authorization", bearer(viewer)))
                .andExpect(status().isOk()).andReturn()).get("inContacts").asBoolean();
    }

    @Test
    void contactsFlow() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        Auth alice = register("ca" + sfx);
        Auth bob = register("cb" + sfx);
        Auth carol = register("cc" + sfx);

        assertFalse(inContacts(alice, bob.userId()));

        // добавить без тела, идемпотентно
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(put("/api/users/{id}/contact", bob.userId()).header("Authorization", bearer(alice)))
                    .andExpect(status().isNoContent());
        }
        assertTrue(inContacts(alice, bob.userId()));
        assertFalse(inContacts(bob, alice.userId())); // односторонне

        // с именем — ставит и override; список отсортирован по отображаемому имени (Aaa < cc...)
        mockMvc.perform(put("/api/users/{id}/contact", carol.userId()).header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Aaa\"}"))
                .andExpect(status().isNoContent());
        JsonNode list = json(mockMvc.perform(get("/api/users/me/contacts").header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(2, list.get("items").size());
        assertEquals("Aaa", list.get("items").get(0).get("displayName").asText());
        assertEquals(carol.userId(), list.get("items").get(0).get("id").asText());
        assertTrue(list.get("items").get(0).get("inContacts").asBoolean());
        assertTrue(list.get("nextCursor").isNull());

        // пагинация
        JsonNode p1 = json(mockMvc.perform(get("/api/users/me/contacts").param("limit", "1").header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andReturn());
        assertEquals(1, p1.get("items").size());
        String cursor = p1.get("nextCursor").asText();
        JsonNode p2 = json(mockMvc.perform(get("/api/users/me/contacts").param("limit", "1").param("cursor", cursor)
                        .header("Authorization", bearer(alice))).andExpect(status().isOk()).andReturn());
        assertEquals(bob.userId(), p2.get("items").get(0).get("id").asText());
        assertTrue(p2.get("nextCursor").isNull());

        // удаление идемпотентно и не трогает override
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(delete("/api/users/{id}/contact", carol.userId()).header("Authorization", bearer(alice)))
                    .andExpect(status().isNoContent());
        }
        assertFalse(inContacts(alice, carol.userId()));
        mockMvc.perform(get("/api/users/me/contact-overrides").header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].displayName").value("Aaa"));

        // себя нельзя, несуществующий — 404
        mockMvc.perform(put("/api/users/{id}/contact", alice.userId()).header("Authorization", bearer(alice)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/users/{id}/contact", UUID.randomUUID()).header("Authorization", bearer(alice)))
                .andExpect(status().isNotFound());
    }

    /** #465: параллельные PUT одной пары — оба 204, без 500 на PK. */
    @Test
    void parallelAddIsIdempotent() throws Exception {
        String sfx = UUID.randomUUID().toString().substring(0, 6);
        Auth alice = register("pa" + sfx);
        Auth bob = register("pb" + sfx);
        for (int round = 0; round < 3; round++) {
            Auth target = round == 0 ? bob : register("pc" + round + sfx);
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
            try {
                java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
                java.util.List<java.util.concurrent.Future<Integer>> fs = new java.util.ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    fs.add(pool.submit(() -> {
                        go.await();
                        return mockMvc.perform(put("/api/users/{id}/contact", target.userId()).header("Authorization", bearer(alice)))
                                .andReturn().getResponse().getStatus();
                    }));
                }
                go.countDown();
                for (var f : fs) assertEquals(204, f.get());
            } finally {
                pool.shutdownNow();
            }
            assertTrue(inContacts(alice, target.userId()));
        }
    }
}
