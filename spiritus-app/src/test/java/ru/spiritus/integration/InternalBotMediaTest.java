package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.LinkFetcher;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;
import ru.spiritus.infrastructure.security.InternalSecretFilter;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #735: файлы ботов — загрузка (octet-stream и URL), доступ по file_id, отправка с вложениями, getFile/content. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spiritus.bots.internal-secret=test-internal-secret")
class InternalBotMediaTest {
    static final String SECRET = "test-internal-secret";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper om;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired AttachmentService attachmentService;
    @Autowired MessageService messageService;
    @MockitoBean LinkFetcher fetcher;

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private JsonNode json(ResultActions r) throws Exception { return om.readTree(r.andReturn().getResponse().getContentAsString()); }

    private record Auth(String bearer, String userId) {}

    private Auth register() throws Exception {
        String name = "im" + sfx();
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsString(om.createObjectNode().put("username", name).put("displayName", name)
                        .put("password", "password123")))).andExpect(status().isCreated()).andReturn();
        JsonNode b = om.readTree(r.getResponse().getContentAsString());
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "im" + sfx() + "bot", "Media Bot", "hash"));
        bots.save(Bot.create(u, null, null, "bot"));
        return u;
    }

    /** Личный чат «человек — бот», человек уже написал (бот может отвечать). */
    private String chatWithBot(Auth alice, User bot) throws Exception {
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bot.getId() + "\"]}")).andExpect(status().isCreated()))
                .get("id").asText();
        mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"hi\"}")).andExpect(status().isCreated());
        return chat;
    }

    private ResultActions raw(MockHttpServletRequestBuilder req, JsonNode body) throws Exception {
        req = req.header(InternalSecretFilter.HEADER, SECRET);
        if (body != null) req = req.contentType(MediaType.APPLICATION_JSON).content(body.toString());
        return mockMvc.perform(req);
    }

    private ResultActions upload(User bot, String name, String kind, String type, byte[] bytes) throws Exception {
        MockHttpServletRequestBuilder req = post("/internal/bots/" + bot.getId() + "/files")
                .header(InternalSecretFilter.HEADER, SECRET).contentType(MediaType.APPLICATION_OCTET_STREAM).content(bytes);
        if (name != null) req = req.header("X-File-Name", name);
        if (kind != null) req = req.header("X-Kind", kind);
        if (type != null) req = req.header("X-Content-Type", type);
        return mockMvc.perform(req);
    }

    private ResultActions fromUrl(User bot, String url, String kind) throws Exception {
        return raw(post("/internal/bots/" + bot.getId() + "/files/url"),
                om.createObjectNode().put("url", url).put("kind", kind));
    }

    @Test
    void uploadSendGetFileAndDownload() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWithBot(alice, bot);
        byte[] bytes = {1, 2, 3, 4};
        JsonNode file = json(upload(bot, "pic.png", "IMAGE", "image/png", bytes).andExpect(status().isCreated()));
        String id = file.get("fileId").asText();
        assertEquals("IMAGE", file.get("kind").asText());
        assertEquals("pic.png", file.get("fileName").asText());
        assertEquals(4, file.get("sizeBytes").asLong());

        ObjectNode body = om.createObjectNode().put("chatId", chat).put("text", "caption");
        body.putArray("attachmentIds").add(id);
        JsonNode sent = json(raw(post("/internal/bots/" + bot.getId() + "/messages"), body).andExpect(status().isCreated()));
        assertEquals(id, sent.get("attachments").get(0).get("fileId").asText());

        // без текста, но с вложением — допустимо
        JsonNode second = json(upload(bot, "d.txt", null, "text/plain", new byte[]{7}).andExpect(status().isCreated()));
        assertEquals("DOCUMENT", second.get("kind").asText());
        ObjectNode noText = om.createObjectNode().put("chatId", chat);
        noText.putArray("attachmentIds").add(second.get("fileId").asText());
        raw(post("/internal/bots/" + bot.getId() + "/messages"), noText).andExpect(status().isCreated());

        raw(get("/internal/bots/" + bot.getId() + "/files/" + id), null).andExpect(status().isOk());
        mockMvc.perform(get("/internal/bots/" + bot.getId() + "/files/" + id + "/content")
                        .header(InternalSecretFilter.HEADER, SECRET))
                .andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void resendingKnownFileIdClonesIt() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWithBot(alice, bot);
        String id = json(upload(bot, "a.png", "IMAGE", "image/png", new byte[]{1, 2}).andExpect(status().isCreated()))
                .get("fileId").asText();
        ObjectNode body = om.createObjectNode().put("chatId", chat);
        body.putArray("attachmentIds").add(id);
        String first = json(raw(post("/internal/bots/" + bot.getId() + "/messages"), body).andExpect(status().isCreated()))
                .get("attachments").get(0).get("fileId").asText();
        String again = json(raw(post("/internal/bots/" + bot.getId() + "/messages"), body).andExpect(status().isCreated()))
                .get("attachments").get(0).get("fileId").asText();
        assertEquals(id, first);
        assertNotEquals(id, again);
    }

    @Test
    void mixedAlbumKeepsRequestOrder() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chat = chatWithBot(alice, bot);
        String known = json(upload(bot, "a.png", "IMAGE", "image/png", new byte[]{1}).andExpect(status().isCreated()))
                .get("fileId").asText();
        ObjectNode first = om.createObjectNode().put("chatId", chat);
        first.putArray("attachmentIds").add(known);
        raw(post("/internal/bots/" + bot.getId() + "/messages"), first).andExpect(status().isCreated());
        String fresh1 = json(upload(bot, "b.png", "IMAGE", "image/png", new byte[]{2}).andExpect(status().isCreated()))
                .get("fileId").asText();
        String fresh2 = json(upload(bot, "c.png", "IMAGE", "image/png", new byte[]{3}).andExpect(status().isCreated()))
                .get("fileId").asText();
        // known (клон) между двумя новыми: порядок ответа должен совпасть с порядком запроса
        ObjectNode album = om.createObjectNode().put("chatId", chat);
        album.putArray("attachmentIds").add(fresh1).add(known).add(fresh2);
        JsonNode sent = json(raw(post("/internal/bots/" + bot.getId() + "/messages"), album).andExpect(status().isCreated()));
        JsonNode at = sent.get("attachments");
        assertEquals(3, at.size());
        assertEquals(fresh1, at.get(0).get("fileId").asText());
        assertEquals("a.png", at.get(1).get("fileName").asText());
        assertNotEquals(known, at.get(1).get("fileId").asText());
        assertEquals(fresh2, at.get(2).get("fileId").asText());
    }

    @Test
    void foreignFileIsWrongFileId() throws Exception {
        Auth alice = register();
        User bot = newBot();
        User stranger = newBot();
        String chat = chatWithBot(alice, bot);
        var file = attachmentService.upload(UUID.fromString(alice.userId()), "h.png", "image/png", 2, null, null, null,
                new ByteArrayInputStream(new byte[]{1, 2}));
        messageService.sendMessage(UUID.fromString(alice.userId()), UUID.fromString(chat), "see", List.of(file.getId()),
                null, null, null);
        // бот в чате — видит файл человека
        raw(get("/internal/bots/" + bot.getId() + "/files/" + file.getId()), null).andExpect(status().isOk());
        // чужой бот и несуществующий id — 400 wrong file_id
        assertEquals("wrong file_id", json(raw(get("/internal/bots/" + stranger.getId() + "/files/" + file.getId()), null)
                .andExpect(status().isBadRequest())).path("message").asText());
        raw(get("/internal/bots/" + stranger.getId() + "/files/" + file.getId() + "/content"), null).andExpect(status().isBadRequest());
        raw(get("/internal/bots/" + bot.getId() + "/files/" + UUID.randomUUID()), null).andExpect(status().isBadRequest());
        // отправка чужого file_id — тоже 400
        String strangerChat = chatWithBot(alice, stranger);
        ObjectNode body = om.createObjectNode().put("chatId", strangerChat);
        body.putArray("attachmentIds").add(file.getId().toString());
        raw(post("/internal/bots/" + stranger.getId() + "/messages"), body).andExpect(status().isBadRequest());
    }

    @Test
    void emptyUploadIsRejected() throws Exception {
        User bot = newBot();
        upload(bot, "x.bin", null, null, new byte[0]).andExpect(status().isBadRequest());
    }

    // ---- URL ----

    private static LinkFetcher.Response ok(String type, byte[] body, boolean truncated) {
        return new LinkFetcher.Response(200, null, type, body, truncated);
    }

    @Test
    void urlDownloadUsesLimitsPerKind() throws Exception {
        User bot = newBot();
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(ok("image/jpeg; charset=x", new byte[]{1, 2, 3}, false));
        JsonNode f = json(fromUrl(bot, "https://example.com/img/cat.jpg", "IMAGE").andExpect(status().isCreated()));
        assertEquals("IMAGE", f.get("kind").asText());
        assertEquals("image/jpeg", f.get("contentType").asText());
        assertEquals("cat.jpg", f.get("fileName").asText());
        ArgumentCaptor<Long> max = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> timeout = ArgumentCaptor.forClass(Long.class);
        verify(fetcher, atLeastOnce()).fetch(any(URI.class), max.capture(), timeout.capture());
        assertEquals(5L * 1024 * 1024, max.getValue());
        assertTrue(timeout.getValue() <= 30_000 && timeout.getValue() > 25_000, "timeout " + timeout.getValue());

        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(ok("application/pdf", new byte[]{1}, false));
        fromUrl(bot, "https://example.com/a.pdf", "DOCUMENT").andExpect(status().isCreated());
        verify(fetcher, atLeastOnce()).fetch(any(URI.class), max.capture(), timeout.capture());
        assertEquals(20L * 1024 * 1024, max.getValue());
    }

    @Test
    void urlRejections() throws Exception {
        User bot = newBot();
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenThrow(new IOException("address not allowed"));
        assertEquals("wrong HTTP URL", json(fromUrl(bot, "http://127.0.0.1/x.png", "IMAGE").andExpect(status().isBadRequest()))
                .path("message").asText());
        assertEquals("wrong HTTP URL", json(fromUrl(bot, "http://169.254.169.254/latest", "DOCUMENT")
                .andExpect(status().isBadRequest())).path("message").asText());

        // не картинка под видом фото; превышение лимита; не 200
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(ok("text/html", new byte[]{1}, false));
        fromUrl(bot, "https://example.com/p", "IMAGE").andExpect(status().isBadRequest());
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(ok("image/png", new byte[]{1}, true));
        assertEquals("file is too big", json(fromUrl(bot, "https://example.com/big.png", "IMAGE")
                .andExpect(status().isBadRequest())).path("message").asText());
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(new LinkFetcher.Response(404, null, "text/plain", new byte[]{1}, false));
        fromUrl(bot, "https://example.com/none", "DOCUMENT").andExpect(status().isBadRequest());
        // нет схемы / blank
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenThrow(new IOException("scheme not allowed"));
        fromUrl(bot, "ftp://example.com/x", "DOCUMENT").andExpect(status().isBadRequest());
    }

    @Test
    void redirectsAreFollowedAndRechecked() throws Exception {
        User bot = newBot();
        // редирект на внутренний адрес: второй хоп отклоняется fetcher-ом
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenAnswer(inv -> {
            URI u = inv.getArgument(0);
            if (u.getHost().equals("example.com")) return new LinkFetcher.Response(302, "http://127.0.0.1/secret", null, new byte[0], false);
            throw new IOException("address not allowed");
        });
        assertEquals("wrong HTTP URL", json(fromUrl(bot, "https://example.com/r", "DOCUMENT")
                .andExpect(status().isBadRequest())).path("message").asText());

        // один нормальный редирект (относительный Location) — успех
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenAnswer(inv -> {
            URI u = inv.getArgument(0);
            if (u.getPath().equals("/a")) return new LinkFetcher.Response(301, "/b.bin", null, new byte[0], false);
            return ok("application/octet-stream", new byte[]{9}, false);
        });
        JsonNode f = json(fromUrl(bot, "https://example.com/a", "DOCUMENT").andExpect(status().isCreated()));
        assertEquals("b.bin", f.get("fileName").asText());

        // бесконечная цепочка редиректов: не больше трёх
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong()))
                .thenReturn(new LinkFetcher.Response(302, "https://example.com/loop", null, new byte[0], false));
        fromUrl(bot, "https://example.com/loop", "DOCUMENT").andExpect(status().isBadRequest());
    }

    @Test
    void downloadedBytesMatch() throws Exception {
        User bot = newBot();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G'};
        when(fetcher.fetch(any(URI.class), anyLong(), anyLong())).thenReturn(ok("image/png", png, false));
        String id = json(fromUrl(bot, "https://example.com/p.png", "IMAGE").andExpect(status().isCreated())).get("fileId").asText();
        byte[] got = mockMvc.perform(get("/internal/bots/" + bot.getId() + "/files/" + id + "/content")
                        .header(InternalSecretFilter.HEADER, SECRET))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertArrayEquals(png, got);
    }
}
