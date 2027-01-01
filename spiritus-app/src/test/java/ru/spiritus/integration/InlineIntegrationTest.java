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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.InlineService;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #700: inline-режим ботов — запрос, таймаут, кеш, отправка «via @bot», превью, данные бота. */
@SpringBootTest(properties = "spiritus.bots.inline-timeout-ms=300")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InlineIntegrationTest {

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        RecordingPublisher recordingInlinePublisher() { return new RecordingPublisher(); }
    }

    static class RecordingPublisher implements BotUpdatePublisher {
        final List<InlineQuery> queries = new CopyOnWriteArrayList<>();
        final List<ChosenInlineResult> chosen = new CopyOnWriteArrayList<>();
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) { }
        @Override public void publishInlineQuery(InlineQuery update) { queries.add(update); }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { chosen.add(update); }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired AttachmentRepository attachments;
    @Autowired FileStorage fileStorage;
    @Autowired ru.spiritus.application.port.out.StickerPackRepository stickerPacks;
    @Autowired RecordingPublisher publisher;
    @Autowired InlineService inline;

    private record Auth(String token, String userId) {}
    private record Setup(Auth alice, User bot, String chatId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private Auth register(String username) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode b = json(r);
        return new Auth(b.get("accessToken").asText(), b.get("id").asText());
    }

    private String bearer(Auth a) { return "Bearer " + a.token(); }

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private User newBot(boolean inlineEnabled) {
        User u = users.save(User.createOfKind(UserKind.BOT, "ib" + sfx() + "bot", "Inline Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "inline bot");
        bot.configureInline(inlineEnabled, inlineEnabled ? "Искать..." : null);
        bots.save(bot);
        return u;
    }

    private Setup setup(boolean inlineEnabled) throws Exception {
        Auth alice = register("al" + sfx());
        User bot = newBot(inlineEnabled);
        String chatId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bot.getId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        return new Setup(alice, bot, chatId);
    }

    private ResultActions ask(Auth who, User bot, String q, String chatId) throws Exception {
        var req = get("/api/inline").header("Authorization", bearer(who))
                .param("botUsername", bot.getUsername()).param("q", q);
        if (chatId != null) req.param("chatId", chatId);
        return mockMvc.perform(req);
    }

    /** Дожидается завершения асинхронного ответа (если он был) и возвращает итог. */
    private ResultActions finish(ResultActions actions) throws Exception {
        MvcResult r = actions.andReturn();
        if (!r.getRequest().isAsyncStarted()) return actions;
        r.getAsyncResult(5000);
        return mockMvc.perform(asyncDispatch(r));
    }

    private UUID lastQueryId() { return publisher.queries.get(publisher.queries.size() - 1).queryId(); }

    private static InlineService.RawAnswer answer(int cacheTime, boolean personal, String... results) throws Exception {
        ObjectMapper m = new ObjectMapper();
        List<JsonNode> list = new java.util.ArrayList<>();
        for (String r : results) list.add(m.readTree(r));
        return new InlineService.RawAnswer(list, cacheTime, personal, "n2", m.readTree("{\"text\":\"Настроить\",\"startParameter\":\"setup\"}"));
    }

    private static String article(String id, String text) {
        return "{\"type\":\"article\",\"id\":\"" + id + "\",\"title\":\"T " + id + "\",\"message\":{\"text\":\"" + text
                + "\",\"replyMarkup\":{\"inline_keyboard\":[[{\"text\":\"Да\",\"callback_data\":\"yes\"}]]}}}";
    }

    private Attachment botImage(User bot) {
        String key = "inline-test/" + UUID.randomUUID();
        byte[] bytes = {1, 2, 3, 4};
        fileStorage.put(key, new ByteArrayInputStream(bytes), bytes.length);
        return attachments.save(Attachment.createUnattached(bot.getId(), AttachmentKind.IMAGE, "pic.png", "image/png", bytes.length, null, key));
    }

    @Test
    void inlineAnswered() throws Exception {
        Setup s = setup(true);
        int before = publisher.queries.size();
        ResultActions pending = ask(s.alice(), s.bot(), "кот", s.chatId());
        assertEquals(before + 1, publisher.queries.size());
        BotUpdatePublisher.InlineQuery event = publisher.queries.get(before);
        assertEquals(s.bot().getId(), event.botUserId());
        assertEquals(UUID.fromString(s.alice().userId()), event.fromUserId());
        assertEquals("кот", event.query());
        assertEquals(UUID.fromString(s.chatId()), event.chatId());
        assertEquals("DIRECT", event.chatType());

        // неизвестный тип и результат без обязательных полей сервер отбрасывает
        inline.complete(event.queryId(), answer(60, false,
                article("a1", "Привет"),
                "{\"type\":\"video\",\"id\":\"v1\"}",
                "{\"type\":\"photo\",\"id\":\"p1\"}"));
        finish(pending).andExpect(status().isOk())
                .andExpect(jsonPath("$.queryId").value(event.queryId().toString()))
                .andExpect(jsonPath("$.results.length()").value(1))
                .andExpect(jsonPath("$.results[0].type").value("article"))
                .andExpect(jsonPath("$.results[0].id").value("a1"))
                .andExpect(jsonPath("$.results[0].message.text").value("Привет"))
                .andExpect(jsonPath("$.results[0].message.replyMarkup.inline_keyboard[0][0].callback_data").value("yes"))
                .andExpect(jsonPath("$.nextOffset").value("n2"))
                .andExpect(jsonPath("$.cacheTime").value(60))
                .andExpect(jsonPath("$.switchPm.startParameter").value("setup"));
    }

    @Test
    void inlineTimeout() throws Exception {
        Setup s = setup(true);
        finish(ask(s.alice(), s.bot(), "x", null)).andExpect(status().isOk())
                .andExpect(content().json("{\"results\":[]}", true));
    }

    @Test
    void inlineDisabled() throws Exception {
        Setup s = setup(false);
        int before = publisher.queries.size();
        finish(ask(s.alice(), s.bot(), "x", s.chatId())).andExpect(status().isOk())
                .andExpect(content().json("{\"results\":[]}", true));
        assertEquals(before, publisher.queries.size());
    }

    @Test
    void inlineValidation() throws Exception {
        Setup s = setup(true);
        // q длиннее 256
        ask(s.alice(), s.bot(), "q".repeat(257), null).andExpect(status().isBadRequest());
        // неизвестный бот
        mockMvc.perform(get("/api/inline").header("Authorization", bearer(s.alice())).param("botUsername", "nobody" + sfx() + "bot"))
                .andExpect(status().isNotFound());
        // не участник чата
        Auth stranger = register("st" + sfx());
        ask(stranger, s.bot(), "x", s.chatId()).andExpect(status().isForbidden());
        // SECRET-чат
        Auth bob = register("bo" + sfx());
        String secret = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        ask(s.alice(), s.bot(), "x", secret).andExpect(status().isForbidden());
    }

    @Test
    void inlineCache() throws Exception {
        Setup s = setup(true);
        ResultActions first = ask(s.alice(), s.bot(), "cache", null);
        UUID q1 = lastQueryId();
        inline.complete(q1, answer(300, false, article("a1", "Один")));
        finish(first).andExpect(status().isOk());
        int published = publisher.queries.size();

        // повтор в пределах cacheTime — из кеша, новой публикации нет, queryId свой
        JsonNode second = json(finish(ask(s.alice(), s.bot(), "cache", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.results[0].id").value("a1")).andReturn());
        assertEquals(published, publisher.queries.size());
        assertNotEquals(q1.toString(), second.get("queryId").asText());
        // другой пользователь, общий (не персональный) кеш — тоже без публикации
        Auth bob = register("bo" + sfx());
        finish(ask(bob, s.bot(), "cache", null)).andExpect(status().isOk()).andExpect(jsonPath("$.results[0].id").value("a1"));
        assertEquals(published, publisher.queries.size());
        // другой запрос — уходит боту
        ask(s.alice(), s.bot(), "other", null);
        assertEquals(published + 1, publisher.queries.size());
    }

    @Test
    void inlinePersonalCache() throws Exception {
        Setup s = setup(true);
        Auth bob = register("bo" + sfx());
        ResultActions first = ask(s.alice(), s.bot(), "mine", null);
        inline.complete(lastQueryId(), answer(300, true, article("a1", "Для Алисы")));
        finish(first).andExpect(status().isOk());
        int published = publisher.queries.size();
        // тому же пользователю — из кеша
        finish(ask(s.alice(), s.bot(), "mine", null)).andExpect(jsonPath("$.results[0].id").value("a1"));
        assertEquals(published, publisher.queries.size());
        // другому — кеш персональный, запрос уходит боту
        ask(bob, s.bot(), "mine", null);
        assertEquals(published + 1, publisher.queries.size());
    }

    @Test
    void inlineSendArticle() throws Exception {
        Setup s = setup(true);
        ResultActions pending = ask(s.alice(), s.bot(), "art", s.chatId());
        UUID queryId = lastQueryId();
        inline.complete(queryId, answer(0, false, article("a1", "Текст статьи")));
        finish(pending).andExpect(status().isOk());

        int chosenBefore = publisher.chosen.size();
        MvcResult sent = mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"a1\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value(s.alice().userId()))
                .andExpect(jsonPath("$.body").value("Текст статьи"))
                .andExpect(jsonPath("$.viaBot.id").value(s.bot().getId().toString()))
                .andExpect(jsonPath("$.viaBot.username").value(s.bot().getUsername()))
                .andExpect(jsonPath("$.replyMarkup.inline_keyboard[0][0].callback_data").value("yes"))
                .andReturn();
        JsonNode msg = json(sent);
        assertEquals(chosenBefore + 1, publisher.chosen.size());
        BotUpdatePublisher.ChosenInlineResult chosen = publisher.chosen.get(chosenBefore);
        assertEquals(queryId, chosen.queryId());
        assertEquals("a1", chosen.resultId());
        assertEquals(s.bot().getId(), chosen.botUserId());
        assertEquals("art", chosen.query());
        assertEquals(UUID.fromString(msg.get("id").asText()), chosen.messageId());
        assertTrue(chosen.chatSeq() > 0);

        // viaBot приходит и в ленте (батч)
        JsonNode list = json(mockMvc.perform(get("/api/chats/{c}/messages", s.chatId()).header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk()).andReturn());
        JsonNode items = list.isArray() ? list : list.get("items");
        assertEquals(s.bot().getUsername(), items.get(0).get("viaBot").get("username").asText());

        // #740: «via @bot» сохраняется при пересылке
        mockMvc.perform(post("/api/chats/{c}/messages/forward", s.chatId()).header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceMessageId\":\"" + msg.get("id").asText() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.viaBot.username").value(s.bot().getUsername()));

        // чужой resultId — 404
        mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"zzz\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isNotFound());
        // не участник целевого чата — 403
        Auth stranger = register("st" + sfx());
        mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"a1\",\"chatId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().is4xxClientError());
        // чужой queryId — 404
        mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(stranger))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"a1\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void inlineSendPhoto() throws Exception {
        Setup s = setup(true);
        Attachment pic = botImage(s.bot());
        ResultActions pending = ask(s.alice(), s.bot(), "pic", s.chatId());
        UUID queryId = lastQueryId();
        inline.complete(queryId, answer(0, false,
                "{\"type\":\"photo\",\"id\":\"p1\",\"attachmentId\":\"" + pic.getId() + "\",\"width\":10,\"height\":20,\"caption\":\"Подпись\"}",
                // чужое вложение отбрасывается
                "{\"type\":\"photo\",\"id\":\"p2\",\"attachmentId\":\"" + UUID.randomUUID() + "\"}"));
        finish(pending).andExpect(status().isOk())
                .andExpect(jsonPath("$.results.length()").value(1))
                .andExpect(jsonPath("$.results[0].previewUrl").value("/api/inline/" + queryId + "/results/p1/preview"))
                .andExpect(jsonPath("$.results[0].width").value(10))
                .andExpect(jsonPath("$.results[0].caption").value("Подпись"));

        JsonNode msg = json(mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"p1\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value("Подпись"))
                .andExpect(jsonPath("$.viaBot.username").value(s.bot().getUsername()))
                .andExpect(jsonPath("$.attachments.length()").value(1))
                .andExpect(jsonPath("$.attachments[0].fileName").value("pic.png"))
                .andReturn());
        // вложение скопировано: оригинал бота остался неприсоединённым и пригоден для повторного использования
        assertNotEquals(pic.getId().toString(), msg.get("attachments").get(0).get("id").asText());
        assertFalse(attachments.findById(pic.getId()).orElseThrow().isAttached());
    }

    @Test
    void inlineSendSticker() throws Exception {
        Setup s = setup(true);
        // пак принадлежит боту, не публичный и НЕ установлен у alice — отправка всё равно разрешена
        var pack = stickerPacks.savePack(ru.spiritus.domain.StickerPack.create(s.bot().getId(), "Bot pack", null, false));
        String key = "inline-test/sticker-" + UUID.randomUUID();
        byte[] bytes = {9, 8, 7};
        fileStorage.put(key, new ByteArrayInputStream(bytes), bytes.length);
        var sticker = stickerPacks.saveSticker(ru.spiritus.domain.Sticker.create(pack.getId(), key, "image/webp", bytes.length, 512, 512, "🙂", 0));
        var deleted = ru.spiritus.domain.Sticker.create(pack.getId(), key, "image/webp", bytes.length, 512, 512, "🙂", 1);
        deleted.softDelete(java.time.Instant.now());
        stickerPacks.saveSticker(deleted);

        ResultActions pending = ask(s.alice(), s.bot(), "stk", s.chatId());
        UUID queryId = lastQueryId();
        inline.complete(queryId, answer(0, false,
                "{\"type\":\"sticker\",\"id\":\"s1\",\"stickerId\":\"" + sticker.getId() + "\"}",
                "{\"type\":\"sticker\",\"id\":\"s2\",\"stickerId\":\"" + deleted.getId() + "\"}",
                "{\"type\":\"sticker\",\"id\":\"s3\",\"stickerId\":\"" + UUID.randomUUID() + "\"}"));
        finish(pending).andExpect(status().isOk())
                .andExpect(jsonPath("$.results.length()").value(1))
                .andExpect(jsonPath("$.results[0].stickerId").value(sticker.getId().toString()));

        byte[] preview = mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", queryId, "s1").header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(bytes, preview);

        mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"s1\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.senderId").value(s.alice().userId()))
                .andExpect(jsonPath("$.stickerId").value(sticker.getId().toString()))
                .andExpect(jsonPath("$.viaBot.username").value(s.bot().getUsername()));
    }

    @Test
    void inlineChatIdOnlyForParticipantBot() throws Exception {
        Setup s = setup(true);
        Auth bob = register("bo" + sfx());
        // группа alice+bob без бота: боту уходит только chatType
        String group = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"g" + sfx() + "\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        ask(s.alice(), s.bot(), "g", group);
        BotUpdatePublisher.InlineQuery e = publisher.queries.get(publisher.queries.size() - 1);
        assertNull(e.chatId());
        assertEquals("GROUP", e.chatType());
    }

    /** #715: сверх лимита на пару пользователь+бот — 429, inline_query не публикуется. */
    @Test
    void inlineRateLimited() throws Exception {
        Setup s = setup(true);
        Object oldPerMinute = ReflectionTestUtils.getField(inline, "ratePerMinute");
        ReflectionTestUtils.setField(inline, "ratePerMinute", 2);
        try {
            ask(s.alice(), s.bot(), "r1", null);
            ask(s.alice(), s.bot(), "r2", null);
            int published = publisher.queries.size();
            ask(s.alice(), s.bot(), "r3", null).andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("err_rate_limited"));
            assertEquals(published, publisher.queries.size());
            // другой пользователь лимит не делит
            Auth bob = register("bo" + sfx());
            ask(bob, s.bot(), "r1", null);
            assertEquals(published + 1, publisher.queries.size());
        } finally {
            ReflectionTestUtils.setField(inline, "ratePerMinute", oldPerMinute);
        }
    }

    @Test
    void inlineSendExpired() throws Exception {
        Setup s = setup(true);
        Object oldTtl = ReflectionTestUtils.getField(inline, "queryTtlMs");
        ReflectionTestUtils.setField(inline, "queryTtlMs", 1L);
        try {
            ResultActions pending = ask(s.alice(), s.bot(), "exp", s.chatId());
            UUID queryId = lastQueryId();
            inline.complete(queryId, answer(0, false, article("a1", "t")));
            finish(pending).andExpect(status().isOk());
            Thread.sleep(30);
            mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"queryId\":\"" + queryId + "\",\"resultId\":\"a1\",\"chatId\":\"" + s.chatId() + "\"}"))
                    .andExpect(status().isNotFound());
        } finally {
            ReflectionTestUtils.setField(inline, "queryTtlMs", oldTtl);
        }
        // вообще неизвестный queryId
        mockMvc.perform(post("/api/inline/send").header("Authorization", bearer(s.alice()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"queryId\":\"" + UUID.randomUUID() + "\",\"resultId\":\"a1\",\"chatId\":\"" + s.chatId() + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void inlinePreview() throws Exception {
        Setup s = setup(true);
        Attachment pic = botImage(s.bot());
        ResultActions pending = ask(s.alice(), s.bot(), "pv", null);
        UUID queryId = lastQueryId();
        inline.complete(queryId, answer(0, false,
                "{\"type\":\"photo\",\"id\":\"p1\",\"attachmentId\":\"" + pic.getId() + "\"}", article("a1", "t")));
        finish(pending).andExpect(status().isOk());

        byte[] body = mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", queryId, "p1").header("Authorization", bearer(s.alice())))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(new byte[]{1, 2, 3, 4}, body);
        // у статьи превью нет; чужой resultId; чужой пользователь; неизвестный queryId
        mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", queryId, "a1").header("Authorization", bearer(s.alice())))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", queryId, "nope").header("Authorization", bearer(s.alice())))
                .andExpect(status().isNotFound());
        Auth stranger = register("st" + sfx());
        mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", queryId, "p1").header("Authorization", bearer(stranger)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/inline/{q}/results/{r}/preview", UUID.randomUUID(), "p1").header("Authorization", bearer(s.alice())))
                .andExpect(status().isNotFound());
    }

    @Test
    void inlineBotInfo() throws Exception {
        Setup on = setup(true);
        mockMvc.perform(get("/api/inline/bot").header("Authorization", bearer(on.alice())).param("username", "@" + on.bot().getUsername()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.botId").value(on.bot().getId().toString()))
                .andExpect(jsonPath("$.username").value(on.bot().getUsername()))
                .andExpect(jsonPath("$.displayName").value("Inline Bot"))
                .andExpect(jsonPath("$.placeholder").value("Искать..."));
        Setup off = setup(false);
        mockMvc.perform(get("/api/inline/bot").header("Authorization", bearer(off.alice())).param("username", off.bot().getUsername()))
                .andExpect(status().isNotFound());
    }
}
