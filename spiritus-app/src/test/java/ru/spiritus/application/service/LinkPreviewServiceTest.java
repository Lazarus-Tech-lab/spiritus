package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.LinkFetcher;
import ru.spiritus.application.port.out.LinkPreviewRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.LinkPreview;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LinkPreviewServiceTest {
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0, 0};

    final Map<UUID, LinkPreview> store = new HashMap<>();
    final List<String> files = new ArrayList<>();
    final List<URI> requested = new ArrayList<>();
    Map<String, LinkFetcher.Response> pages = new HashMap<>();
    MessageEventPublisher publisher = mock(MessageEventPublisher.class);
    LinkPreviewService service;
    UUID chatId = UUID.randomUUID(), messageId = UUID.randomUUID(), user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        LinkPreviewRepository repo = new LinkPreviewRepository() {
            public LinkPreview save(LinkPreview p) { store.put(p.messageId(), p); return p; }
            public Optional<LinkPreview> findByMessageId(UUID id) { return Optional.ofNullable(store.get(id)); }
            public Map<UUID, LinkPreview> findByMessageIds(Collection<UUID> ids) { return store; }
            public void deleteByMessageId(UUID id) { store.remove(id); }
        };
        FileStorage storage = new FileStorage() {
            public void put(String key, java.io.InputStream in, long size) { files.add(key); }
            public java.io.InputStream get(String key) { return new java.io.ByteArrayInputStream(PNG); }
            public void delete(String key) { files.remove(key); }
        };
        LinkFetcher fetcher = (uri, max) -> {
            requested.add(uri);
            LinkFetcher.Response r = pages.get(uri.toString());
            if (r == null) throw new IOException("blocked or unknown");
            return r;
        };
        current = new ru.spiritus.domain.Message[1];
        ru.spiritus.application.port.out.MessageRepository messages = mock(ru.spiritus.application.port.out.MessageRepository.class);
        when(messages.findById(any())).thenAnswer(i -> Optional.ofNullable(current[0]));
        service = new LinkPreviewService(repo, storage, fetcher, publisher, messages) {
            @Override public void build(UUID c, UUID m, UUID a, String body) {
                if (!staleOverride) setCurrent(body);
                super.build(c, m, a, body);
            }
        };
    }

    ru.spiritus.domain.Message[] current;
    boolean staleOverride;

    void setCurrent(String body) {
        ru.spiritus.domain.Message m = mock(ru.spiritus.domain.Message.class);
        when(m.getBody()).thenReturn(body);
        when(m.isDeleted()).thenReturn(false);
        current[0] = m;
    }

    @Test
    void staleLinkIsNotSavedAndImageIsRemoved() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, false));
        // пока качали, сообщение отредактировали: в хранилище уже другой текст
        staleOverride = true;
        setCurrent("уже без ссылки");
        service.build(chatId, messageId, user, "https://example.com/page");
        assertTrue(store.isEmpty());
        assertTrue(files.isEmpty());
        verify(publisher, never()).publishChatEvent(any());
    }

    @Test
    void removeDeletesPreviewAndFile() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, false));
        service.build(chatId, messageId, user, "https://example.com/page");
        assertFalse(files.isEmpty());
        service.remove(messageId);
        assertTrue(store.isEmpty());
        assertTrue(files.isEmpty());
    }

    static LinkFetcher.Response html(String body) {
        return new LinkFetcher.Response(200, null, "text/html; charset=utf-8", body.getBytes(StandardCharsets.UTF_8), false);
    }

    static final String OG = "<html><head><title>Fallback</title>"
            + "<meta property=\"og:title\" content=\"Hello &amp; welcome\">"
            + "<meta property='og:description' content='Desc'>"
            + "<meta property=\"og:site_name\" content=\"Example\">"
            + "<meta property=\"og:image\" content=\"/img.png\"></head></html>";

    @Test
    void firstUrlPicksFirstHttpLinkAndStripsPunctuation() {
        assertEquals("https://a.com/x?y=1", LinkPreviewService.firstUrl("смотри (https://a.com/x?y=1), ещё http://b.com"));
        assertNull(LinkPreviewService.firstUrl("ftp://a.com file:///etc/passwd"));
        assertNull(LinkPreviewService.firstUrl(null));
    }

    @Test
    void parsesOpenGraphAndResolvesRelativeImage() {
        var og = LinkPreviewService.parseOg(OG, URI.create("https://example.com/page"));
        assertEquals("Hello & welcome", og.title());
        assertEquals("Desc", og.description());
        assertEquals("Example", og.siteName());
        assertEquals("https://example.com/img.png", og.image());
    }

    @Test
    void fallsBackToTitleTag() {
        var og = LinkPreviewService.parseOg("<title> Just\n title </title>", URI.create("https://e.com"));
        assertEquals("Just title", og.title());
        assertNull(og.image());
    }

    @Test
    void buildStoresPreviewImageAndPublishesUpdate() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, false));

        service.build(chatId, messageId, user, "go https://example.com/page");

        LinkPreview p = store.get(messageId);
        assertNotNull(p);
        assertEquals("Hello & welcome", p.title());
        assertNotNull(p.imageStorageKey());
        assertEquals(1, files.size());
        verify(publisher).publishChatEvent(argThatType(ChatEvent.MESSAGE_UPDATED));
    }

    private static ChatEvent argThatType(String type) {
        return org.mockito.ArgumentMatchers.argThat(e -> e != null && type.equals(e.type()));
    }

    @Test
    void oversizedImageIsDroppedButPreviewKept() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, true));

        service.build(chatId, messageId, user, "https://example.com/page");

        assertNotNull(store.get(messageId));
        assertNull(store.get(messageId).imageStorageKey());
        assertTrue(files.isEmpty());
    }

    @Test
    void nonImageBytesAreNotStored() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/svg+xml",
                "<svg xmlns='http://www.w3.org/2000/svg'></svg>".getBytes(StandardCharsets.UTF_8), false));

        service.build(chatId, messageId, user, "https://example.com/page");

        assertNull(store.get(messageId).imageStorageKey());
    }

    @Test
    void fetchFailureMeansNoPreviewAndNoEvent() {
        service.build(chatId, messageId, user, "http://127.0.0.1/admin");

        assertTrue(store.isEmpty());
        verify(publisher, never()).publishChatEvent(any());
    }

    @Test
    void redirectsAreFollowedEachHopThroughFetcherAndLimited() {
        pages.put("https://a.com/", new LinkFetcher.Response(302, "https://b.com/", null, new byte[0], false));
        pages.put("https://b.com/", html(OG));
        pages.put("https://b.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, false));
        service.build(chatId, messageId, user, "https://a.com/");
        assertNotNull(store.get(messageId));
        assertTrue(requested.contains(URI.create("https://b.com/")));

        // цепочка длиннее лимита и редирект в запрещённый адрес — без превью
        store.clear();
        UUID other = UUID.randomUUID();
        for (int i = 0; i < 6; i++) {
            pages.put("https://loop.com/" + i, new LinkFetcher.Response(302, "https://loop.com/" + (i + 1), null, new byte[0], false));
        }
        service.build(chatId, other, user, "https://loop.com/0");
        assertNull(store.get(other));
        pages.put("https://c.com/", new LinkFetcher.Response(302, "http://169.254.169.254/latest", null, new byte[0], false));
        service.build(chatId, other, user, "https://c.com/");
        assertNull(store.get(other));
    }

    @Test
    void nonHtmlContentGivesNoPreview() {
        pages.put("https://example.com/file", new LinkFetcher.Response(200, null, "application/pdf", "x".getBytes(), false));
        service.build(chatId, messageId, user, "https://example.com/file");
        assertTrue(store.isEmpty());
    }

    @Test
    void editWithoutLinkRemovesOldPreview() {
        pages.put("https://example.com/page", html(OG));
        pages.put("https://example.com/img.png", new LinkFetcher.Response(200, null, "image/png", PNG, false));
        service.build(chatId, messageId, user, "https://example.com/page");

        service.build(chatId, messageId, user, "без ссылки");

        assertTrue(store.isEmpty());
        assertTrue(files.isEmpty());
    }
}
