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
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.domain.SystemAccount;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #697: «Что нового» от @spiritus — отчёт версии, идемпотентность, платформы, отписка, настройки. */
@SpringBootTest(properties = "spiritus.system.login-notice.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReleaseNotesIntegrationTest {
    private static final String V = "1.38.77";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ChatRepository chats;

    private record Auth(String token, UUID userId, String username) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register() throws Exception {
        String username = "rn" + UUID.randomUUID().toString().substring(0, 8);
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(b.get("accessToken").asText(), UUID.fromString(b.get("id").asText()), username);
    }

    private void report(Auth a, String platform, String version) throws Exception {
        mockMvc.perform(post("/api/users/me/app-version").header("Authorization", bearer(a))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"platform\":\"" + platform + "\",\"version\":\"" + version + "\"}"))
                .andExpect(status().isNoContent());
    }

    private List<JsonNode> notes(Auth a) throws Exception {
        UUID chat = chats.findDirectChatIdByPair(a.userId(), SystemAccount.ID).orElse(null);
        if (chat == null) return List.of();
        JsonNode page = json(mockMvc.perform(get("/api/chats/{c}/messages", chat).param("limit", "100")
                .header("Authorization", bearer(a))).andExpect(status().isOk()).andReturn());
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode m : page.get("items"))
            if (m.get("body").asText().startsWith("Что нового")) out.add(m);
        return out;
    }

    private <T> T await(Supplier<T> s, java.util.function.Predicate<T> ok) throws Exception {
        T v = s.get();
        for (int i = 0; i < 100 && !ok.test(v); i++) { Thread.sleep(100); v = s.get(); }
        assertTrue(ok.test(v), "условие не выполнилось: " + v);
        return v;
    }

    private List<JsonNode> notesNow(Auth a) {
        try { return notes(a); } catch (Exception e) { throw new RuntimeException(e); }
    }

    @Test
    void reportIsIdempotentAcrossDevicesAndPlatforms() throws Exception {
        Auth a = register();
        report(a, "android", V);
        List<JsonNode> first = await(() -> notesNow(a), l -> l.size() == 1);
        assertTrue(first.get(0).get("body").asText().startsWith("Что нового в " + V));
        assertEquals("rn:optout", first.get(0).get("replyMarkup").get("inline_keyboard").get(0).get(0).get("callback_data").asText());

        report(a, "android", V);          // повтор / второе устройство / переустановка
        report(a, "web", "0.0.1");        // другая платформа: уже доставлено
        Thread.sleep(300);
        assertEquals(1, notes(a).size());

        Auth b = register();
        report(b, "web", "1.0.0");        // веб: текущей считается новейшая версия каталога
        await(() -> notesNow(b), l -> l.size() == 1);
        report(b, "android", V);
        Thread.sleep(300);
        assertEquals(1, notes(b).size());
    }

    @Test
    void invalidInputIs400() throws Exception {
        Auth a = register();
        for (String body : new String[]{
                "{\"platform\":\"ios\",\"version\":\"1.0\"}", "{\"platform\":\"android\",\"version\":\"1.0-beta\"}",
                "{\"platform\":\"android\"}"}) {
            mockMvc.perform(post("/api/users/me/app-version").header("Authorization", bearer(a))
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
    }

    @Test
    void optoutButtonStopsNotesButNotLoginNotices() throws Exception {
        Auth a = register();
        report(a, "android", "1.38.76"); // нет файла — сообщений нет, но и ошибок нет
        JsonNode msg = null;
        report(a, "android", V);
        msg = await(() -> notesNow(a), l -> l.size() == 1).get(0);
        UUID chat = chats.findDirectChatIdByPair(a.userId(), SystemAccount.ID).orElseThrow();

        MvcResult r = mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", chat, msg.get("id").asText())
                .header("Authorization", bearer(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"rn:optout\"}")).andReturn();
        if (r.getRequest().isAsyncStarted()) r = mockMvc.perform(asyncDispatch(r)).andReturn();
        assertEquals(200, r.getResponse().getStatus());
        assertEquals("Больше не пришлю", json(r).get("text").asText());

        JsonNode after = json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", chat, msg.get("id").asText())
                .header("Authorization", bearer(a))).andExpect(status().isOk()).andReturn());
        assertTrue(after.get("replyMarkup") == null || after.get("replyMarkup").isNull());
        mockMvc.perform(get("/api/users/me/notification-settings").header("Authorization", bearer(a)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.releaseNotesOptOut").value(true));

        // вход по-прежнему уведомляет
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + a.username() + "\",\"password\":\"password123\",\"deviceName\":\"RN-Dev\"}"))
                .andExpect(status().isOk());
        await(() -> {
            try {
                JsonNode page = json(mockMvc.perform(get("/api/chats/{c}/messages", chat).param("limit", "100")
                        .header("Authorization", bearer(a))).andReturn());
                for (JsonNode m : page.get("items")) if (m.get("body").asText().contains("RN-Dev")) return true;
                return false;
            } catch (Exception e) { throw new RuntimeException(e); }
        }, ok -> ok);
    }

    @Test
    void optedOutUserGetsNothingAndResubscribeDoesNotFlushArchive() throws Exception {
        Auth a = register();
        mockMvc.perform(patch("/api/users/me/notification-settings").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"releaseNotesOptOut\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.releaseNotesOptOut").value(true));
        report(a, "android", V);
        Thread.sleep(300);
        assertEquals(0, notes(a).size());

        mockMvc.perform(patch("/api/users/me/notification-settings").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"releaseNotesOptOut\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.releaseNotesOptOut").value(false));
        mockMvc.perform(get("/api/users/me/notification-settings").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.releaseNotesOptOut").value(false));
        report(a, "android", V);
        Thread.sleep(300);
        assertEquals(0, notes(a).size(), "версия учтена, архив не высыпается");
    }
}
