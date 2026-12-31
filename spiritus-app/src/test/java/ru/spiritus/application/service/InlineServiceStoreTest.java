package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.memory.InMemoryInlineStore;
import ru.spiritus.infrastructure.memory.InMemoryRateLimiter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** #715: кеш ответов и реестр queryId живут в общем {@link ru.spiritus.application.port.out.InlineStore}, а не в экземпляре сервиса. */
class InlineServiceStoreTest {
    private static final ObjectMapper M = new ObjectMapper();

    private InMemoryInlineStore store;
    private InMemoryRateLimiter limiter;
    private UserRepository users;
    private BotRepository bots;
    private MessageService messages;
    private BotUpdatePublisher publisher1;
    private BotUpdatePublisher publisher2;
    private User botUser;
    private InlineService s1;
    private InlineService s2;

    @BeforeEach
    void setUp() {
        store = new InMemoryInlineStore();
        limiter = new InMemoryRateLimiter();
        users = mock(UserRepository.class);
        bots = mock(BotRepository.class);
        messages = mock(MessageService.class);
        publisher1 = mock(BotUpdatePublisher.class);
        publisher2 = mock(BotUpdatePublisher.class);
        botUser = User.createOfKind(UserKind.BOT, "storebot", "Store Bot", "hash");
        Bot bot = Bot.create(botUser, null, null, "d");
        bot.configureInline(true, "q");
        when(users.findByUsernameIgnoreCase("storebot")).thenReturn(java.util.Optional.of(botUser));
        when(bots.findByUserId(botUser.getId())).thenReturn(java.util.Optional.of(bot));
        s1 = service(publisher1, 600_000L, 100);
        s2 = service(publisher2, 600_000L, 100);
    }

    private InlineService service(BotUpdatePublisher publisher, long ttlMs, int perMinute) {
        return new InlineService(users, bots, mock(ChatRepository.class), mock(AttachmentRepository.class),
                mock(FileStorage.class), mock(StickerPackService.class), messages, publisher, limiter, store,
                1000, ttlMs, 100, perMinute);
    }

    private static InlineService.RawAnswer raw(int cacheTime, boolean personal, String id, String text) throws Exception {
        List<JsonNode> list = new ArrayList<>();
        list.add(M.readTree("{\"type\":\"article\",\"id\":\"" + id + "\",\"title\":\"T\",\"message\":{\"text\":\"" + text
                + "\",\"replyMarkup\":{\"inline_keyboard\":[[{\"text\":\"Да\",\"callback_data\":\"yes\"}]]}},"
                + "\"replyMarkup\":{\"inline_keyboard\":[[{\"text\":\"Нет\",\"callback_data\":\"no\"}]]}}"));
        return new InlineService.RawAnswer(list, cacheTime, personal, "n2",
                M.readTree("{\"text\":\"Настроить\",\"startParameter\":\"setup\"}"));
    }

    /** Запрос + ответ бота через переданный сервис; возвращает итог. */
    private InlineService.Answer ask(InlineService svc, BotUpdatePublisher pub, UUID user, String q, InlineService.RawAnswer answer)
            throws Exception {
        clearInvocations(pub);
        CompletableFuture<InlineService.Answer> f = svc.query(user, "storebot", q, null, null);
        ArgumentCaptor<BotUpdatePublisher.InlineQuery> c = ArgumentCaptor.forClass(BotUpdatePublisher.InlineQuery.class);
        verify(pub).publishInlineQuery(c.capture());
        svc.complete(c.getValue().queryId(), answer);
        return f.get();
    }

    @Test
    void cacheSharedBetweenInstancesAndRoundTrip() throws Exception {
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        InlineService.Answer first = ask(s1, publisher1, alice, "cats", raw(300, false, "a1", "Один"));
        assertEquals(1, first.results().size());

        // второй экземпляр отдаёт из общего кеша: бот не получает запрос, у ответа новый queryId
        InlineService.Answer second = s2.query(bob, "storebot", "cats", null, null).get();
        verify(publisher2, never()).publishInlineQuery(any());
        assertNotEquals(first.queryId(), second.queryId());
        assertEquals(first.results(), second.results()); // JSON-round-trip без потерь (replyMarkup, message)
        assertEquals("a1", second.results().get(0).id());
        assertNotNull(second.results().get(0).replyMarkup());
        assertNotNull(second.results().get(0).messageReplyMarkup());
        assertEquals("n2", second.nextOffset());
        assertEquals(new InlineService.SwitchPm("Настроить", "setup"), second.switchPm());
        assertEquals(300, second.cacheTime());
    }

    @Test
    void zeroCacheTimeIsNotCached() throws Exception {
        UUID alice = UUID.randomUUID();
        ask(s1, publisher1, alice, "nocache", raw(0, false, "a1", "t"));
        CompletableFuture<InlineService.Answer> again = s2.query(alice, "storebot", "nocache", null, null);
        verify(publisher2).publishInlineQuery(any()); // промах кеша — бот спрошен снова
        assertFalse(again.isDone());
    }

    @Test
    void personalCacheIsPerUser() throws Exception {
        UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
        ask(s1, publisher1, alice, "mine", raw(300, true, "a1", "t"));
        // тот же пользователь на другом экземпляре — кеш
        s2.query(alice, "storebot", "mine", null, null).get();
        verify(publisher2, never()).publishInlineQuery(any());
        // другой пользователь — персональный кеш не виден
        s2.query(bob, "storebot", "mine", null, null);
        verify(publisher2).publishInlineQuery(any());
    }

    @Test
    void queryIdRegisteredByOtherInstanceWorks() throws Exception {
        UUID alice = UUID.randomUUID(), chat = UUID.randomUUID();
        InlineService.Answer a = ask(s1, publisher1, alice, "send", raw(0, false, "a1", "Привет"));
        when(messages.sendInlineResult(any(), any(), any(), any(), any(), anyList(), any(), any(), any()))
                .thenReturn(Message.create(chat, alice, "Привет"));

        Message sent = s2.send(alice, a.queryId(), "a1", chat, null, null);

        assertNotNull(sent);
        verify(messages).sendInlineResult(eq(alice), eq(chat), eq(botUser.getId()), eq("Привет"), any(), anyList(),
                any(), any(), any());
        verify(publisher2).publishChosenInlineResult(any());
        // чужой пользователь и неизвестный queryId — 404
        assertEquals(404, assertThrows(ApiException.class, () -> s2.send(UUID.randomUUID(), a.queryId(), "a1", chat, null, null)).getHttpStatus());
        assertEquals(404, assertThrows(ApiException.class, () -> s2.send(alice, UUID.randomUUID(), "a1", chat, null, null)).getHttpStatus());
        assertEquals(404, assertThrows(ApiException.class, () -> s2.preview(alice, a.queryId(), "zzz")).getHttpStatus());
    }

    @Test
    void expiredQueryIdIsNotFound() throws Exception {
        UUID alice = UUID.randomUUID(), chat = UUID.randomUUID();
        InlineService shortLived = service(publisher1, 1L, 100);
        InlineService.Answer a = ask(shortLived, publisher1, alice, "exp", raw(0, false, "a1", "t"));
        Thread.sleep(30);
        assertEquals(404, assertThrows(ApiException.class, () -> s2.send(alice, a.queryId(), "a1", chat, null, null)).getHttpStatus());
    }

    @Test
    void rateLimitPerUserAndBot() throws Exception {
        InlineService limited = service(publisher1, 600_000L, 2);
        UUID alice = UUID.randomUUID();
        limited.query(alice, "storebot", "1", null, null);
        limited.query(alice, "storebot", "2", null, null);
        ApiException e = assertThrows(ApiException.class, () -> limited.query(alice, "storebot", "3", null, null));
        assertEquals(429, e.getHttpStatus());
        assertEquals("err_rate_limited", e.getCode());
        verify(publisher1, times(2)).publishInlineQuery(any());
    }

    @Test
    void nullMarkupsSurviveRoundTrip() throws Exception {
        UUID alice = UUID.randomUUID(), chat = UUID.randomUUID();
        List<JsonNode> list = new ArrayList<>();
        list.add(M.readTree("{\"type\":\"article\",\"id\":\"plain\",\"title\":\"T\",\"message\":{\"text\":\"x\"}}"));
        list.add(M.readTree("{\"type\":\"article\",\"id\":\"kb\",\"title\":\"T\",\"message\":{\"text\":\"y\"},"
                + "\"replyMarkup\":{\"inline_keyboard\":[[{\"text\":\"Нет\",\"callback_data\":\"no\"}]]}}"));
        InlineService.Answer a = ask(s1, publisher1, alice, "nulls", new InlineService.RawAnswer(list, 300, false, null, null));
        assertEquals(2, a.results().size());

        InlineService.Answer cached = s2.query(alice, "storebot", "nulls", null, null).get();
        InlineResultNormalizer.Result plain = cached.results().get(0), kb = cached.results().get(1);
        assertNull(plain.replyMarkup());
        assertNull(plain.messageReplyMarkup());
        assertNotNull(kb.replyMarkup());
        assertTrue(kb.replyMarkup().has("inline_keyboard"));
        assertNull(kb.messageReplyMarkup());

        // send по реестру другого экземпляра: клавиатура на месте, у «plain» разметки нет (не строка "null")
        when(messages.sendInlineResult(any(), any(), any(), any(), any(), anyList(), any(), any(), any()))
                .thenReturn(Message.create(chat, alice, "y"));
        s2.send(alice, a.queryId(), "kb", chat, null, null);
        s2.send(alice, a.queryId(), "plain", chat, null, null);
        verify(messages).sendInlineResult(eq(alice), eq(chat), any(), eq("y"),
                org.mockito.ArgumentMatchers.argThat(m -> m != null && m.contains("inline_keyboard")), anyList(), any(), any(), any());
        verify(messages).sendInlineResult(eq(alice), eq(chat), any(), eq("x"), isNull(), anyList(), any(), any(), any());
    }
}
