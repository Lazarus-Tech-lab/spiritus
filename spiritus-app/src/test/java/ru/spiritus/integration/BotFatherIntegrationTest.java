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
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.BotTokenService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.BotFather;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #694: @botfather — создание ботов, токены, отзыв, настройки, лимиты, админка. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BotFatherIntegrationTest {
    private static final Pattern TOKEN = Pattern.compile("`(\\d+:[A-Za-z0-9_-]{35})`");

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired BotTokenService tokens;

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

    private UUID chatWithBotFather(Auth a) throws Exception {
        return UUID.fromString(json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + BotFather.ID + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText());
    }

    private List<JsonNode> botMessages(Auth a, UUID chat) throws Exception {
        JsonNode page = json(mockMvc.perform(get("/api/chats/{c}/messages", chat).param("limit", "100")
                .header("Authorization", bearer(a))).andExpect(status().isOk()).andReturn());
        List<JsonNode> out = new ArrayList<>();
        page.get("items").forEach(m -> { if (BotFather.ID.toString().equals(m.get("senderId").asText())) out.add(m); });
        return out;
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

    private Set<String> ids(List<JsonNode> l) {
        Set<String> s = new HashSet<>();
        l.forEach(m -> s.add(m.get("id").asText()));
        return s;
    }

    /** Ждёт нового сообщения botfather после действия и возвращает его. */
    private JsonNode awaitNew(Auth a, UUID chat, Set<String> before) throws Exception {
        List<JsonNode> fresh = await(() -> {
            try { return botMessages(a, chat).stream().filter(m -> !before.contains(m.get("id").asText())).toList(); }
            catch (Exception e) { throw new RuntimeException(e); }
        }, l -> !l.isEmpty());
        Thread.sleep(150);
        List<JsonNode> all = botMessages(a, chat).stream().filter(m -> !before.contains(m.get("id").asText()))
                .sorted(java.util.Comparator.comparing(m -> m.get("createdAt").asText())).toList();
        return all.isEmpty() ? fresh.get(0) : all.get(all.size() - 1);
    }

    private JsonNode say(Auth a, UUID chat, String text) throws Exception {
        Set<String> before = ids(botMessages(a, chat));
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(a))
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(java.util.Map.of("body", text))))
                .andExpect(status().isCreated());
        return awaitNew(a, chat, before);
    }

    private MvcResult pressRaw(Auth a, UUID chat, String messageId, String data) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", chat, messageId)
                .header("Authorization", bearer(a)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"" + data + "\"}")).andReturn();
        if (r.getRequest().isAsyncStarted()) r = mockMvc.perform(asyncDispatch(r)).andReturn();
        return r;
    }

    private JsonNode press(Auth a, UUID chat, String messageId, String data) throws Exception {
        MvcResult r = pressRaw(a, chat, messageId, data);
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return json(r);
    }

    private static String button(JsonNode msg, String prefix) {
        for (JsonNode row : msg.get("replyMarkup").get("inline_keyboard"))
            for (JsonNode b : row)
                if (b.has("callback_data") && b.get("callback_data").asText().startsWith(prefix)) return b.get("callback_data").asText();
        throw new AssertionError("нет кнопки " + prefix + " в " + msg.get("replyMarkup"));
    }

    private JsonNode message(Auth a, UUID chat, String id) throws Exception {
        return json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", chat, id).header("Authorization", bearer(a)))
                .andExpect(status().isOk()).andReturn());
    }

    /** /newbot → имя → username; возвращает сообщение с токеном. */
    private JsonNode newBot(Auth a, UUID chat, String username) throws Exception {
        say(a, chat, "/newbot");
        say(a, chat, "Тестовый бот");
        return say(a, chat, username);
    }

    private static String tokenOf(JsonNode msg) {
        Matcher m = TOKEN.matcher(msg.get("body").asText());
        assertTrue(m.find(), "в сообщении нет токена: " + msg.get("body").asText());
        return m.group(1);
    }

    private Bot botOf(String username) {
        return bots.findByUserId(users.findByUsernameIgnoreCase(username).orElseThrow().getId()).orElseThrow();
    }

    @Test
    void accountExistsAndCannotLogIn() throws Exception {
        var bf = users.findById(BotFather.ID).orElseThrow();
        assertEquals(UserKind.SYSTEM, bf.getKind());
        assertEquals("botfather", bf.getUsername());
        assertEquals("!", bf.getPasswordHash());
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"botfather\",\"password\":\"!\"}")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"BotFather\",\"displayName\":\"x\",\"password\":\"password123\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void newBotScenarioAndUsernameValidation() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String taken = "tk" + sfx() + "bot";
        Auth other = register("ot" + sfx());
        newBot(other, chatWithBotFather(other), taken);

        say(alice, chat, "/newbot");
        JsonNode askUsername = say(alice, chat, "Мой бот");
        assertTrue(askUsername.get("body").asText().contains("username"));
        assertTrue(say(alice, chat, "nobots").get("body").asText().contains("оканчиваться на"));
        assertTrue(say(alice, chat, "1bad_bot").get("body").asText().contains("Неверный username"));
        assertTrue(say(alice, chat, taken.toUpperCase()).get("body").asText().contains("занят"));
        assertEquals(0, bots.countByOwner(alice.userId()), "состояние диалога сохраняется, бот не создан");

        String username = "my" + sfx() + "_bot";
        JsonNode msg = say(alice, chat, "@" + username);
        String token = tokenOf(msg);
        assertTrue(token.matches("^\\d+:[A-Za-z0-9_-]{35}$"));
        JsonNode copy = msg.get("replyMarkup").get("inline_keyboard").get(0).get(0);
        assertEquals("Скопировать", copy.get("text").asText());
        assertEquals(token, copy.get("copy_text").get("text").asText());

        User botUser = users.findByUsername(username).orElseThrow();
        assertEquals(UserKind.BOT, botUser.getKind());
        assertEquals(token.substring(0, token.indexOf(':')), String.valueOf(botUser.getTgNum()));
        Bot bot = botOf(username);
        assertEquals(alice.userId(), bot.getOwnerId());
        assertEquals(BotTokenService.hash(token), bot.getTokenHash());
        assertEquals(64, bot.getTokenHash().length());
        assertTrue(token.startsWith(bot.getTokenPrefix()) && bot.getTokenPrefix().length() < token.length() - 20);
        assertNotEquals(token, bot.getTokenHash());
        assertEquals(bot.getUserId(), tokens.authenticate(token).orElseThrow().getUserId());

        // после создания диалог закончен
        assertTrue(say(alice, chat, "просто текст").get("body").asText().contains("/help"));
    }

    @Test
    void botFatherIsFoundBySearchAndDeletedPrefixIsRejected() throws Exception {
        Auth alice = register("al" + sfx());
        JsonNode found = json(mockMvc.perform(get("/api/users/search").param("q", "botfather")
                .header("Authorization", bearer(alice))).andExpect(status().isOk()).andReturn());
        boolean has = false;
        for (JsonNode u : found) has |= "botfather".equals(u.path("username").asText());
        assertTrue(has, found.toString());

        UUID chat = chatWithBotFather(alice);
        say(alice, chat, "/newbot");
        say(alice, chat, "Имя");
        assertTrue(say(alice, chat, "deleted" + sfx() + "bot").get("body").asText().contains("deleted"));
        assertEquals(0, bots.countByOwner(alice.userId()));
    }

    @Test
    void tokenAndRevoke() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "rv" + sfx() + "bot";
        String oldToken = tokenOf(newBot(alice, chat, username));
        Bot bot = botOf(username);
        long num = users.findById(bot.getUserId()).orElseThrow().getTgNum();

        JsonNode pick = say(alice, chat, "/token");
        JsonNode info;
        {
            Set<String> before = ids(botMessages(alice, chat));
            press(alice, chat, pick.get("id").asText(), button(pick, "bf:token:"));
            info = awaitNew(alice, chat, before);
        }
        assertTrue(info.get("body").asText().contains(bot.getTokenPrefix()));
        assertFalse(info.get("body").asText().contains(oldToken), "полный токен не показывается");
        assertTrue(info.get("body").asText().contains("/revoke"));

        JsonNode pickRevoke = say(alice, chat, "/revoke");
        assertEquals("bf:revoke:" + num, button(pickRevoke, "bf:revoke:"));
        Set<String> before = ids(botMessages(alice, chat));
        press(alice, chat, pickRevoke.get("id").asText(), "bf:revoke:" + num);
        String newToken = tokenOf(awaitNew(alice, chat, before));
        assertNotEquals(oldToken, newToken);
        assertTrue(tokens.authenticate(oldToken).isEmpty());
        assertEquals(bot.getUserId(), tokens.authenticate(newToken).orElseThrow().getUserId());
        assertNotEquals(bot.getTokenHash(), botOf(username).getTokenHash());

        // кнопки, которых нет в сообщении, нажать нельзя (400)
        Auth eve = register("ev" + sfx());
        UUID eveChat = chatWithBotFather(eve);
        JsonNode evePick = say(eve, eveChat, "/mybots");
        assertTrue(evePick.get("body").asText().contains("нет ботов"));
        JsonNode eveMsg = say(eve, eveChat, "/help");
        MvcResult foreign = pressRaw(eve, eveChat, eveMsg.get("id").asText(), "bf:revoke:" + num);
        assertTrue(foreign.getResponse().getStatus() >= 400);
        assertTrue(tokens.authenticate(newToken).isPresent());
    }

    @Test
    void myBotsCardAndButtons() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "cd" + sfx() + "bot";
        newBot(alice, chat, username);
        long num = users.findByUsername(username).orElseThrow().getTgNum();

        JsonNode list = say(alice, chat, "/mybots");
        String open = button(list, "bf:card:");
        assertEquals("bf:card:" + num, open);
        press(alice, chat, list.get("id").asText(), open);
        JsonNode card = message(alice, chat, list.get("id").asText());
        assertTrue(card.get("body").asText().contains("@" + username));
        for (String a : new String[]{"token", "revoke", "desc", "about", "cmds", "pic", "priv", "groups", "inline", "del"}) {
            assertEquals("bf:" + a + ":" + num, button(card, "bf:" + a + ":"));
        }

        // приватность и группы переключаются, карточка обновляется
        assertTrue(botOf(username).isPrivacyMode());
        press(alice, chat, card.get("id").asText(), "bf:priv:" + num);
        assertFalse(botOf(username).isPrivacyMode());
        press(alice, chat, card.get("id").asText(), "bf:groups:" + num);
        assertFalse(botOf(username).isCanJoinGroups());
        assertTrue(message(alice, chat, card.get("id").asText()).get("body").asText().contains("Приватность: выключена"));

        // удаление с подтверждением
        press(alice, chat, card.get("id").asText(), "bf:del:" + num);
        JsonNode confirm = message(alice, chat, card.get("id").asText());
        assertTrue(confirm.get("body").asText().contains("Удалить бота"));
        assertEquals(1, bots.countByOwner(alice.userId()));
        press(alice, chat, card.get("id").asText(), "bf:delyes:" + num);
        assertEquals(0, bots.countByOwner(alice.userId()));
        assertTrue(users.findByUsernameIgnoreCase(username).isEmpty(), "username освобождён");
    }

    @Test
    void setInlineEnablesAndDisables() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "in" + sfx() + "bot";
        newBot(alice, chat, username);
        assertFalse(botOf(username).isInlineEnabled());

        JsonNode pick = say(alice, chat, "/setinline");
        Set<String> before = ids(botMessages(alice, chat));
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:inline:"));
        assertTrue(awaitNew(alice, chat, before).get("body").asText().contains("сейчас выключен"));
        assertTrue(say(alice, chat, "x".repeat(65)).get("body").asText().contains("от 1 до 64"));
        assertFalse(botOf(username).isInlineEnabled(), "длинная подсказка не включает режим");
        assertTrue(say(alice, chat, "Поиск…").get("body").asText().contains("включён"));
        assertTrue(botOf(username).isInlineEnabled());
        assertEquals("Поиск…", botOf(username).getInlinePlaceholder());
        mockMvc.perform(get("/api/inline/bot").param("username", username).header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.placeholder").value("Поиск…"));

        JsonNode again = say(alice, chat, "/setinline");
        press(alice, chat, again.get("id").asText(), button(again, "bf:inline:"));
        assertTrue(say(alice, chat, "-").get("body").asText().contains("выключен"));
        assertFalse(botOf(username).isInlineEnabled());
        assertTrue(botOf(username).getInlinePlaceholder() == null);
    }

    @Test
    void setDescriptionAboutCommandsPrivacyJoinGroups() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "st" + sfx() + "bot";
        newBot(alice, chat, username);
        long num = users.findByUsername(username).orElseThrow().getTgNum();

        JsonNode pick = say(alice, chat, "/setdescription");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:desc:"));
        assertTrue(say(alice, chat, "Умный помощник").get("body").asText().contains("Описание обновлено"));
        assertEquals("Умный помощник", botOf(username).getDescription());
        // #710: новое значение сразу видно в API, без кэша
        mockMvc.perform(get("/api/users/{id}", botOf(username).getUserId()).header("Authorization", bearer(alice)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.botDescription").value("Умный помощник"));

        pick = say(alice, chat, "/setabouttext");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:about:"));
        assertTrue(say(alice, chat, "x".repeat(121)).get("body").asText().contains("Слишком длинно"));
        assertTrue(say(alice, chat, "Коротко о боте").get("body").asText().contains("обновлён"));
        assertEquals("Коротко о боте", botOf(username).getAbout());

        pick = say(alice, chat, "/setcommands");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:cmds:"));
        assertTrue(say(alice, chat, "без разделителя").get("body").asText().contains("Не разобрал"));
        assertTrue(say(alice, chat, "start - Начать\n/help - Помощь").get("body").asText().contains("обновлены"));
        Bot bot = botOf(username);
        List<BotCommand> cmds = bots.findCommands(List.of(bot.getUserId()), UUID.randomUUID());
        assertEquals(java.util.Set.of("start", "help"), cmds.stream().map(BotCommand::getCommand).collect(java.util.stream.Collectors.toSet()));

        pick = say(alice, chat, "/setprivacy");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:priv:"));
        assertFalse(botOf(username).isPrivacyMode());
        pick = say(alice, chat, "/setjoingroups");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:groups:"));
        assertFalse(botOf(username).isCanJoinGroups());

        // /cancel сбрасывает диалог
        pick = say(alice, chat, "/setdescription");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:desc:"));
        assertEquals("Отменено.", say(alice, chat, "/cancel").get("body").asText());
        assertTrue(say(alice, chat, "новый текст").get("body").asText().contains("/help"));
        assertEquals("Умный помощник", botOf(username).getDescription());
        assertTrue(say(alice, chat, "/help").get("body").asText().contains("/newbot"));
        assertTrue(num > 0);
    }

    @Test
    void setUserpicWithAttachment() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "pc" + sfx() + "bot";
        newBot(alice, chat, username);
        JsonNode pick = say(alice, chat, "/setuserpic");
        press(alice, chat, pick.get("id").asText(), button(pick, "bf:pic:"));
        assertTrue(say(alice, chat, "не фото").get("body").asText().contains("Пришлите фото"));

        byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");
        String att = json(mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "a.png", "image/png", png)).param("kind", "IMAGE")
                        .header("Authorization", bearer(alice)))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        Set<String> before = ids(botMessages(alice, chat));
        mockMvc.perform(post("/api/chats/{c}/messages", chat).header("Authorization", bearer(alice))
                .contentType(MediaType.APPLICATION_JSON).content("{\"attachmentIds\":[\"" + att + "\"]}"))
                .andExpect(status().isCreated());
        assertTrue(awaitNew(alice, chat, before).get("body").asText().contains("Аватар бота обновлён"));
        assertNotNull(users.findByUsername(username).orElseThrow().getAvatarStorageKey());
    }

    @Test
    void creationLimitAndDisabledFlag() throws Exception {
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        for (int i = 0; i < BotFather.MAX_BOTS_PER_OWNER; i++) {
            User u = users.save(User.createOfKind(UserKind.BOT, "lm" + sfx() + i + "bot", "b", "!"));
            bots.save(Bot.create(u, alice.userId(), null, null));
        }
        assertTrue(say(alice, chat, "/newbot").get("body").asText().contains("лимит"));

        Auth bob = register("bo" + sfx());
        UUID bobChat = chatWithBotFather(bob);
        Auth admin = admin();
        setBotsEnabled(admin, false);
        try {
            assertTrue(say(bob, bobChat, "/newbot").get("body").asText().contains("отключено"));
        } finally {
            setBotsEnabled(admin, true);
        }
        assertTrue(say(bob, bobChat, "/newbot").get("body").asText().contains("Как назвать"));
    }

    private Auth admin() throws Exception {
        if (users.findByUsername("testadmin").isPresent()) {
            JsonNode b = json(mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"testadmin\",\"password\":\"password123\"}")).andExpect(status().isOk()).andReturn());
            return new Auth(b.get("accessToken").asText(), UUID.fromString(b.get("id").asText()), "testadmin");
        }
        return register("testadmin");
    }

    private void setBotsEnabled(Auth admin, boolean enabled) throws Exception {
        mockMvc.perform(put("/api/admin/settings").header("Authorization", bearer(admin))
                .contentType(MediaType.APPLICATION_JSON).content("{\"botsCreationEnabled\":" + enabled + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.botsCreationEnabled").value(enabled));
    }

    @Test
    void adminListsAndRevokes() throws Exception {
        Auth admin = admin();
        Auth alice = register("al" + sfx());
        UUID chat = chatWithBotFather(alice);
        String username = "ad" + sfx() + "bot";
        String token = tokenOf(newBot(alice, chat, username));
        UUID botId = botOf(username).getUserId();

        mockMvc.perform(get("/api/admin/bots").header("Authorization", bearer(alice))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/admin/bots/{id}/revoke", botId).header("Authorization", bearer(alice))).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/admin/settings").header("Authorization", bearer(alice))
                .contentType(MediaType.APPLICATION_JSON).content("{\"botsCreationEnabled\":false}")).andExpect(status().isForbidden());

        JsonNode page = json(mockMvc.perform(get("/api/admin/bots").param("size", "100").header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andReturn());
        assertTrue(page.get("total").asLong() >= 1);
        JsonNode item = null;
        for (JsonNode i : page.get("items")) if (username.equals(i.get("username").asText())) item = i;
        if (item == null) { // новых ботов много — берём последнюю страницу по createdAt desc: наш бот в начале
            fail("бот не найден в списке: " + page);
        }
        assertEquals(alice.username(), item.get("ownerUsername").asText());
        assertTrue(item.get("revokedAt").isNull());

        JsonNode revoked = json(mockMvc.perform(post("/api/admin/bots/{id}/revoke", botId).header("Authorization", bearer(admin)))
                .andExpect(status().isOk()).andReturn());
        assertFalse(revoked.get("revokedAt").isNull());
        assertNull(botOf(username).getTokenHash());
        assertTrue(tokens.authenticate(token).isEmpty());
        mockMvc.perform(post("/api/admin/bots/{id}/revoke", UUID.randomUUID()).header("Authorization", bearer(admin)))
                .andExpect(status().isNotFound());
    }
}
