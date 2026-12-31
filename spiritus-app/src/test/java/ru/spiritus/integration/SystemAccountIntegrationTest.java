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
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.UserKind;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #691: системный аккаунт @spiritus — уведомление о входе, кнопки сеанса, выход везде, справка, объявления. */
@SpringBootTest(properties = "spiritus.system.login-notice.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SystemAccountIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired ChatRepository chats;
    @Autowired MessageRepository messages;

    private record Auth(String token, UUID userId, String username) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }
    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private Auth register(String username) throws Exception {
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth(b.get("accessToken").asText(), UUID.fromString(b.get("id").asText()), username);
    }

    private Auth login(String username, String device) throws Exception {
        JsonNode b = json(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password123\",\"deviceName\":\"" + device + "\"}"))
                .andExpect(status().isOk()).andReturn());
        return new Auth(b.get("accessToken").asText(), UUID.fromString(b.get("id").asText()), username);
    }

    private <T> T await(Supplier<T> supplier, java.util.function.Predicate<T> ok) throws Exception {
        T value = supplier.get();
        for (int i = 0; i < 100 && !ok.test(value); i++) {
            Thread.sleep(100);
            value = supplier.get();
        }
        assertTrue(ok.test(value), "условие не выполнилось: " + value);
        return value;
    }

    private UUID systemChat(Auth a) {
        return chats.findDirectChatIdByPair(a.userId(), SystemAccount.ID).orElse(null);
    }

    private List<JsonNode> history(Auth a, UUID chatId) throws Exception {
        JsonNode page = json(mockMvc.perform(get("/api/chats/{c}/messages", chatId).param("limit", "100")
                .header("Authorization", bearer(a))).andExpect(status().isOk()).andReturn());
        List<JsonNode> out = new ArrayList<>();
        page.get("items").forEach(out::add);
        return out;
    }

    private List<JsonNode> systemMessages(Auth a) throws Exception {
        UUID chat = systemChat(a);
        if (chat == null) return List.of();
        return history(a, chat).stream()
                .filter(m -> SystemAccount.ID.toString().equals(m.get("senderId").asText())).toList();
    }

    private JsonNode loginMessage(Auth a, String device) throws Exception {
        List<JsonNode> found = await(() -> {
            try { return systemMessages(a).stream().filter(m -> m.get("body").asText().contains(device)).toList(); }
            catch (Exception e) { throw new RuntimeException(e); }
        }, l -> !l.isEmpty());
        return found.get(0);
    }

    private static String sidOf(JsonNode msg, String prefix) {
        for (JsonNode row : msg.get("replyMarkup").get("inline_keyboard"))
            for (JsonNode b : row)
                if (b.get("callback_data").asText().startsWith(prefix)) return b.get("callback_data").asText();
        throw new AssertionError("нет кнопки " + prefix);
    }

    private MvcResult press(Auth a, UUID chat, String messageId, String data) throws Exception {
        return mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", chat, messageId)
                .header("Authorization", bearer(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"" + data + "\"}")).andReturn();
    }

    private JsonNode answer(MvcResult r) throws Exception {
        if (r.getRequest().isAsyncStarted()) r = mockMvc.perform(asyncDispatch(r)).andReturn();
        return json(r);
    }

    @Test
    void systemAccountExistsAndCannotLogIn() throws Exception {
        var sys = users.findById(SystemAccount.ID).orElseThrow();
        assertEquals(UserKind.SYSTEM, sys.getKind());
        assertEquals("spiritus", sys.getUsername());
        assertNotNull(sys.getAvatarStorageKey());
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"spiritus\",\"password\":\"!\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"Spiritus\",\"displayName\":\"x\",\"password\":\"password123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void loginSendsMessageWithButtons() throws Exception {
        Auth alice = register("al" + sfx());
        assertNull(systemChat(alice), "регистрация не создаёт чат с @spiritus");
        login(alice.username(), "Pixel-" + alice.username());
        JsonNode msg = loginMessage(alice, "Pixel-" + alice.username());
        assertTrue(msg.get("body").asText().contains("Новый вход"));
        String ok = sidOf(msg, "ok:");
        String revoke = sidOf(msg, "revoke:");
        assertEquals(ok.substring(3), revoke.substring(7));
        assertTrue(revoke.length() <= 64);
        assertEquals("SYSTEM", msg.get("sender") == null ? "SYSTEM" : msg.get("sender").path("kind").asText("SYSTEM"));
    }

    @Test
    void sessionCallbacks() throws Exception {
        Auth alice = register("al" + sfx());
        Auth d1 = login(alice.username(), "D1-" + alice.username());
        Auth d2 = login(alice.username(), "D2-" + alice.username());
        JsonNode m1 = loginMessage(alice, "D1-" + alice.username());
        JsonNode m2 = loginMessage(alice, "D2-" + alice.username());
        UUID chat = systemChat(alice);

        // текущий сеанс завершить нельзя
        JsonNode cur = answer(press(d1, chat, m1.get("id").asText(), sidOf(m1, "revoke:")));
        assertEquals("Это текущий сеанс", cur.get("text").asText());
        assertTrue(cur.get("showAlert").asBoolean());

        // чужой сеанс: кнопка с sid другого пользователя -> 404
        Auth bob = register("bo" + sfx());
        Auth bobLogin = login(bob.username(), "B-" + bob.username());
        JsonNode bm = loginMessage(bob, "B-" + bob.username());
        Message forged = messages.save(Message.create(chat, SystemAccount.ID, "forged")
                .withReplyMarkup("{\"inline_keyboard\":[[{\"text\":\"x\",\"callback_data\":\"" + sidOf(bm, "revoke:") + "\"}]]}"));
        MvcResult foreign = press(alice, chat, forged.getId().toString(), sidOf(bm, "revoke:"));
        assertEquals(404, foreign.getResponse().getStatus());
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(bobLogin))).andExpect(status().isOk());

        // «Это я» снимает кнопки; повтор — 400 (кнопок уже нет)
        JsonNode okAnswer = answer(press(d2, chat, m2.get("id").asText(), sidOf(m2, "ok:")));
        assertTrue(okAnswer.get("text") == null || okAnswer.get("text").isNull());
        JsonNode after = json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", chat, m2.get("id").asText())
                .header("Authorization", bearer(alice))).andExpect(status().isOk()).andReturn());
        assertTrue(after.get("replyMarkup") == null || after.get("replyMarkup").isNull());
        assertEquals(400, press(d2, chat, m2.get("id").asText(), sidOf(m2, "ok:")).getResponse().getStatus());

        // завершить чужое устройство: сеанс отозван, сообщение отредактировано, токен D2 перестал работать
        Auth d3 = login(alice.username(), "D3-" + alice.username());
        JsonNode m3 = loginMessage(alice, "D3-" + alice.username());
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(d3))).andExpect(status().isOk());
        JsonNode rev = answer(press(d1, chat, m3.get("id").asText(), sidOf(m3, "revoke:")));
        assertEquals("Сеанс завершён", rev.get("text").asText());
        mockMvc.perform(get("/api/chats").header("Authorization", bearer(d3))).andExpect(status().isUnauthorized());
        JsonNode edited = json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", chat, m3.get("id").asText())
                .header("Authorization", bearer(alice))).andExpect(status().isOk()).andReturn());
        assertTrue(edited.get("body").asText().endsWith("Сеанс завершён"));
        assertTrue(edited.get("replyMarkup") == null || edited.get("replyMarkup").isNull());
        assertFalse(edited.get("editedAt").isNull());
    }

    @Test
    void logoutAllNotifies() throws Exception {
        Auth alice = register("al" + sfx());
        Auth t = login(alice.username(), "X-" + alice.username());
        loginMessage(alice, "X-" + alice.username());
        mockMvc.perform(post("/api/auth/logout-all").header("Authorization", bearer(t))).andExpect(status().isNoContent());
        Auth again = login(alice.username(), "Y-" + alice.username());
        await(() -> { try { return systemMessages(again); } catch (Exception e) { throw new RuntimeException(e); } },
                l -> l.stream().anyMatch(m -> m.get("body").asText().contains("Выполнен выход на всех устройствах")));
    }

    @Test
    void writingToSystemGivesHelpOncePerDay() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = UUID.fromString(json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + SystemAccount.ID + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText());
        for (String text : new String[]{"привет", "ещё раз"}) {
            mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(alice))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + text + "\"}")).andExpect(status().isCreated());
        }
        await(() -> { try { return systemMessages(alice).size(); } catch (Exception e) { throw new RuntimeException(e); } },
                n -> n >= 1);
        Thread.sleep(500);
        assertEquals(1, systemMessages(alice).stream().filter(m -> m.get("body").asText().startsWith("Я служебный")).count());
        assertEquals(1, systemMessages(alice).size());
    }

    /** #694: справка @spiritus не уходит в чат botfather и наоборот; кнопки bf: не берёт обработчик сеансов. */
    @Test
    void helpIsNotMixedBetweenSystemChats() throws Exception {
        Auth alice = register("al" + sfx());
        UUID spiritusChat = UUID.fromString(json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + SystemAccount.ID + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText());
        UUID fatherChat = UUID.fromString(json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + ru.spiritus.domain.BotFather.ID + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText());
        for (UUID c : new UUID[]{fatherChat, spiritusChat}) {
            mockMvc.perform(post("/api/chats/{c}/messages", c).header("Authorization", bearer(alice))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"привет\"}")).andExpect(status().isCreated());
        }
        List<JsonNode> sys = await(() -> { try { return history(alice, spiritusChat).stream()
                        .filter(m -> SystemAccount.ID.toString().equals(m.get("senderId").asText())).toList(); }
                    catch (Exception e) { throw new RuntimeException(e); } }, l -> !l.isEmpty());
        assertTrue(sys.get(0).get("body").asText().startsWith("Я служебный"));
        List<JsonNode> father = await(() -> { try { return history(alice, fatherChat).stream()
                        .filter(m -> ru.spiritus.domain.BotFather.ID.toString().equals(m.get("senderId").asText())).toList(); }
                    catch (Exception e) { throw new RuntimeException(e); } }, l -> !l.isEmpty());
        Thread.sleep(300);
        assertEquals(1, history(alice, spiritusChat).stream().filter(m -> !alice.userId().toString().equals(m.get("senderId").asText())).count());
        assertFalse(father.get(0).get("body").asText().startsWith("Я служебный"));
        assertTrue(father.get(0).get("body").asText().contains("/help"));
        assertTrue(history(alice, fatherChat).stream().noneMatch(m -> m.get("body").asText().startsWith("Я служебный")));

        var handler = new ru.spiritus.application.service.SessionCallbackHandler(null, null, null, null);
        var botfather = users.findById(ru.spiritus.domain.BotFather.ID).orElseThrow();
        Message withOk = Message.create(fatherChat, botfather.getId(), "x")
                .withReplyMarkup("{\"inline_keyboard\":[[{\"text\":\"x\",\"callback_data\":\"ok:1\"}]]}");
        assertFalse(handler.supports(botfather, withOk));
        assertTrue(handler.supports(users.findById(SystemAccount.ID).orElseThrow(), withOk));
    }

    @Test
    void adminAnnounce() throws Exception {
        Auth admin = users.findByUsername("testadmin").isPresent() ? login("testadmin", "adm") : register("testadmin");
        Auth alice = register("al" + sfx());
        String key = "k-" + sfx();
        String text = "Плановые работы " + key;
        String body = "{\"text\":\"" + text + "\",\"key\":\"" + key + "\"}";
        mockMvc.perform(post("/api/admin/announce").header("Authorization", bearer(alice))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        JsonNode first = json(mockMvc.perform(post("/api/admin/announce").header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn());
        assertTrue(first.get("created").asBoolean());
        assertTrue(first.get("recipients").asInt() >= 2);
        await(() -> { try { return systemMessages(alice); } catch (Exception e) { throw new RuntimeException(e); } },
                l -> l.stream().anyMatch(m -> m.get("body").asText().equals(text)));
        JsonNode second = json(mockMvc.perform(post("/api/admin/announce").header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn());
        assertFalse(second.get("created").asBoolean());
        Thread.sleep(300);
        assertEquals(1, systemMessages(alice).stream().filter(m -> m.get("body").asText().equals(text)).count());
        mockMvc.perform(post("/api/admin/announce").header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content("{\"text\":\"\",\"key\":\"a\"}")).andExpect(status().isBadRequest());
    }
}
