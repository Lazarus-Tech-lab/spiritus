package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.net.URI;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #714: /internal/bots/** — общий секрет (401/403, fail-closed), отправка текста от бота, /api/** с JWT не затронут. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotApiTest {
    static final String SECRET = "test-internal-secret";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired InternalSecretFilter secretFilter;

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private record Auth(String bearer, String userId) {}

    private Auth register() throws Exception {
        String name = "ib" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + name + "\",\"displayName\":\"" + name + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "ib" + sfx() + "bot", "Int Bot", "hash"));
        bots.save(Bot.create(u, null, null, "bot"));
        return u;
    }

    private String direct(Auth who, String otherId) throws Exception {
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + otherId + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions send(UUID bot, String secret, String chatId, String text) throws Exception {
        var req = post("/internal/bots/" + bot + "/messages").contentType(MediaType.APPLICATION_JSON)
                .content("{\"chatId\":\"" + chatId + "\",\"text\":\"" + text + "\"}");
        if (secret != null) req = req.header(InternalSecretFilter.HEADER, secret);
        return mockMvc.perform(req);
    }

    @Test
    void missingSecretIs401WrongSecretIs403() throws Exception {
        UUID bot = UUID.randomUUID();
        String chat = UUID.randomUUID().toString();
        send(bot, null, chat, "x").andExpect(status().isUnauthorized());
        send(bot, "wrong", chat, "x").andExpect(status().isForbidden());
        // JWT пользователя не заменяет секрет
        Auth alice = register();
        mockMvc.perform(post("/internal/bots/" + bot + "/messages").header("Authorization", alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void encodedInternalPathStillRequiresSecret() throws Exception {
        // /%69nternal/** раскодируется в /internal/** — фильтр секрета не должен пропускать такой путь.
        URI uri = URI.create("/%69nternal/bots/" + UUID.randomUUID() + "/messages");
        mockMvc.perform(post(uri).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + UUID.randomUUID() + "\",\"text\":\"x\"}"))
                .andExpect(status().isUnauthorized());
        // 403 на неверный секрет даёт только InternalSecretFilter — значит, путь попал во внутреннюю цепочку
        mockMvc.perform(post(uri).header(InternalSecretFilter.HEADER, "wrong").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"chatId\":\"" + UUID.randomUUID() + "\",\"text\":\"x\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void systemAccountIsForbidden() throws Exception {
        // @spiritus/@botfather — SYSTEM: даже с верным секретом внутренний API им не доступен (403 раньше поиска чата).
        // Bot.create требует kind=BOT, поэтому заводим бота и переводим его аккаунт в SYSTEM (запись bots остаётся).
        User sys = newBot();
        users.save(sys.withKind(UserKind.SYSTEM));
        send(sys.getId(), SECRET, UUID.randomUUID().toString(), "x").andExpect(status().isForbidden());
        // SYSTEM без записи bots тоже не проходит (404 «bot» — поиск бота идёт раньше проверки kind)
        User plain = users.save(User.createOfKind(UserKind.SYSTEM, "ib" + sfx() + "sys", "Sys", "hash"));
        send(plain.getId(), SECRET, UUID.randomUUID().toString(), "x").andExpect(status().isNotFound());
    }

    @Test
    void emptyConfiguredSecretIsFailClosed() throws Exception {
        ReflectionTestUtils.setField(secretFilter, "secret", "");
        try {
            send(UUID.randomUUID(), "", UUID.randomUUID().toString(), "x").andExpect(status().isForbidden());
            send(UUID.randomUUID(), SECRET, UUID.randomUUID().toString(), "x").andExpect(status().isForbidden());
        } finally {
            ReflectionTestUtils.setField(secretFilter, "secret", SECRET);
        }
    }

    @Test
    void botSendsTextIntoDirectChat() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = direct(alice, bot.getId().toString());
        // #696: бот не пишет первым — сначала человек (как «Начать»)
        mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"/start\"}")).andExpect(status().isCreated());

        JsonNode first = json(send(bot.getId(), SECRET, chat, "hello").andExpect(status().isCreated()).andReturn());
        assertEquals(chat, first.get("chatId").asText());
        assertTrue(first.get("chatSeq").asLong() > 0);
        JsonNode second = json(send(bot.getId(), SECRET, chat, "again").andExpect(status().isCreated()).andReturn());
        assertEquals(first.get("chatSeq").asLong() + 1, second.get("chatSeq").asLong());

        JsonNode list = json(mockMvc.perform(get("/api/chats/" + chat + "/messages").header("Authorization", alice.bearer()))
                .andExpect(status().isOk()).andReturn());
        assertTrue(list.toString().contains("hello"));
    }

    @Test
    void errorsMapToAppStatuses() throws Exception {
        Auth alice = register();
        Auth bob = register();
        User bot = newBot();
        String chat = direct(alice, bot.getId().toString());
        String foreign = direct(alice, bob.userId());

        send(bot.getId(), SECRET, foreign, "x").andExpect(status().isForbidden());
        send(bot.getId(), SECRET, UUID.randomUUID().toString(), "x").andExpect(status().isNotFound());
        send(bot.getId(), SECRET, chat, "   ").andExpect(status().isBadRequest());
        send(UUID.randomUUID(), SECRET, chat, "x").andExpect(status().isNotFound());
    }

    @Test
    void userApiStillWorksWithJwt() throws Exception {
        Auth alice = register();
        mockMvc.perform(get("/api/chats").header("Authorization", alice.bearer())).andExpect(status().isOk());
        mockMvc.perform(get("/api/chats")).andExpect(status().isUnauthorized());
    }
}
