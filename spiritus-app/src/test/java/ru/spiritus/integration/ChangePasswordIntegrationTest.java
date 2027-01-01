package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.domain.SystemAccount;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #704: смена пароля — отзыв остальных сеансов, текущий живёт, уведомление от @spiritus. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ChangePasswordIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ChatRepository chats;

    private record Sess(String token, String refresh, UUID userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private String refreshOf(MvcResult r) {
        String h = r.getResponse().getHeader("Set-Cookie");
        assertNotNull(h);
        return h.substring(h.indexOf('=') + 1, h.indexOf(';'));
    }

    private Sess register(String u) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + u + "\",\"displayName\":\"" + u + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode b = json(r);
        return new Sess(b.get("accessToken").asText(), refreshOf(r), UUID.fromString(b.get("id").asText()));
    }

    private MvcResult loginRaw(String u, String pass) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + u + "\",\"password\":\"" + pass + "\",\"deviceName\":\"d\"}")).andReturn();
    }

    private Sess login(String u, String pass) throws Exception {
        MvcResult r = loginRaw(u, pass);
        assertEquals(200, r.getResponse().getStatus());
        JsonNode b = json(r);
        return new Sess(b.get("accessToken").asText(), refreshOf(r), UUID.fromString(b.get("id").asText()));
    }

    private int refreshStatus(Sess s) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").cookie(new Cookie("refreshToken", s.refresh())))
                .andReturn().getResponse().getStatus();
    }

    private MvcResult change(Sess s, String cur, String neu) throws Exception {
        return mockMvc.perform(post("/api/users/me/password").header("Authorization", "Bearer " + s.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + cur + "\",\"newPassword\":\"" + neu + "\"}")).andReturn();
    }

    @Test
    void wrongCurrentPasswordIs400AndNothingChanges() throws Exception {
        String u = "cp" + UUID.randomUUID().toString().substring(0, 6);
        Sess a = register(u);
        MvcResult r = change(a, "nope-nope", "newpassword1");
        assertEquals(400, r.getResponse().getStatus());
        assertEquals("err_wrong_password", json(r).get("code").asText());
        assertEquals(200, loginRaw(u, "password123").getResponse().getStatus());
    }

    @Test
    void tooShortNewPasswordIsValidationError() throws Exception {
        Sess a = register("cp" + UUID.randomUUID().toString().substring(0, 6));
        MvcResult r = change(a, "password123", "short");
        assertEquals(400, r.getResponse().getStatus());
        assertEquals("err_validation", json(r).get("code").asText());
    }

    @Test
    void changeRevokesOtherSessionsKeepsCurrentAndNotifies() throws Exception {
        String u = "cp" + UUID.randomUUID().toString().substring(0, 6);
        Sess a = register(u);
        Sess b = login(u, "password123");
        assertEquals(204, change(a, "password123", "newpassword1").getResponse().getStatus());

        assertEquals(401, refreshStatus(b));
        assertEquals(200, refreshStatus(a));
        assertEquals(401, loginRaw(u, "password123").getResponse().getStatus());
        assertEquals(200, loginRaw(u, "newpassword1").getResponse().getStatus());

        UUID chat = null;
        for (int i = 0; i < 100 && chat == null; i++) {
            chat = chats.findDirectChatIdByPair(a.userId(), SystemAccount.ID).orElse(null);
            if (chat == null) Thread.sleep(100);
        }
        assertNotNull(chat);
        String token = login(u, "newpassword1").token();
        boolean found = false;
        boolean loggedOutAll = false;
        for (int i = 0; i < 100 && !found; i++) {
            JsonNode page = json(mockMvc.perform(get("/api/chats/{c}/messages", chat).param("limit", "100")
                    .header("Authorization", "Bearer " + token)).andReturn());
            for (JsonNode m : page.get("items")) {
                String body = m.get("body").asText();
                if (body.contains("Пароль вашего аккаунта был изменён")) found = true;
                if (body.contains("Выполнен выход на всех устройствах")) loggedOutAll = true;
            }
            if (!found) Thread.sleep(100);
        }
        assertTrue(found, "нет уведомления о смене пароля");
        assertFalse(loggedOutAll);
    }
}
