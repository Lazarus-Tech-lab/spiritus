package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.LinkFetcher;
import ru.spiritus.application.port.out.LinkPreviewRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.domain.LinkPreview;
import ru.spiritus.domain.Message;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * #19: превью первой http(s)-ссылки текстового сообщения (OpenGraph). Строится асинхронно после коммита отправки/правки,
 * сбой — просто сообщение без превью; готовое превью сообщается событием message.updated. В SECRET-чатах не строится
 * (решает вызывающий). Сеть — только через {@link LinkFetcher} (защита от SSRF там).
 */
@Service
public class LinkPreviewService {
    public static final long MAX_HTML_BYTES = 512 * 1024;
    public static final long MAX_IMAGE_BYTES = 2L * 1024 * 1024;
    static final int MAX_REDIRECTS = 3;
    static final int MAX_TITLE = 256;
    static final int MAX_DESCRIPTION = 512;

    private static final Logger log = LoggerFactory.getLogger(LinkPreviewService.class);
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern META = Pattern.compile("<meta\\s[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*\"?([-\\w]+)", Pattern.CASE_INSENSITIVE);

    /** Разобранные OpenGraph-поля (image — абсолютный URL или null). */
    public record Og(String title, String description, String siteName, String image) {}

    public record ImageData(byte[] bytes, String contentType) {}

    private final LinkPreviewRepository repository;
    private final FileStorage fileStorage;
    private final LinkFetcher fetcher;
    private final MessageEventPublisher publisher;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(100), r -> {
                Thread t = new Thread(r, "link-preview");
                t.setDaemon(true);
                return t;
            }, new ThreadPoolExecutor.DiscardPolicy());

    private final MessageRepository messageRepository;

    public LinkPreviewService(LinkPreviewRepository repository, FileStorage fileStorage, LinkFetcher fetcher,
                              MessageEventPublisher publisher, MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
        this.repository = repository;
        this.fileStorage = fileStorage;
        this.fetcher = fetcher;
        this.publisher = publisher;
    }

    /** Поставить построение превью в фон (не блокирует и не бросает). */
    public void submit(UUID chatId, UUID messageId, UUID actorId, String body) {
        try {
            executor.execute(() -> {
                try {
                    build(chatId, messageId, actorId, body);
                } catch (RuntimeException e) {
                    log.debug("link preview failed for {}: {}", messageId, e.toString());
                }
            });
        } catch (RuntimeException e) {
            log.debug("link preview not scheduled: {}", e.toString());
        }
    }

    /** Синхронно строит превью; публикует message.updated, если превью изменилось. Публично для тестов. */
    public void build(UUID chatId, UUID messageId, UUID actorId, String body) {
        String url = firstUrl(body);
        if (!isCurrent(messageId, url)) return;
        Optional<LinkPreview> old = repository.findByMessageId(messageId);
        if (url == null) {
            if (old.isPresent()) {
                removeOld(old.get());
                publisher.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, actorId, messageId, Instant.now()));
            }
            return;
        }
        if (old.isPresent() && old.get().url().equals(url)) return;
        LinkPreview fresh = fetchPreview(messageId, url);
        if (fresh == null) {
            if (old.isPresent()) {
                removeOld(old.get());
                publisher.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, actorId, messageId, Instant.now()));
            }
            return;
        }
        // пока качали страницу, сообщение могли отредактировать/удалить: устаревшее превью не сохраняем
        if (!isCurrent(messageId, url)) {
            if (fresh.imageStorageKey() != null) {
                try { fileStorage.delete(fresh.imageStorageKey()); } catch (RuntimeException ignored) { }
            }
            return;
        }
        old.ifPresent(this::removeOld);
        repository.save(fresh);
        publisher.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, actorId, messageId, Instant.now()));
    }

    /** Актуальна ли ссылка: сообщение живо, и его текущий текст по-прежнему даёт тот же url. */
    private boolean isCurrent(UUID messageId, String url) {
        Message m = messageRepository.findById(messageId).orElse(null);
        return m != null && !m.isDeleted() && java.util.Objects.equals(firstUrl(m.getBody()), url);
    }

    /** Сообщение удалено: убрать превью и файл картинки (без событий). */
    public void remove(UUID messageId) {
        try {
            repository.findByMessageId(messageId).ifPresent(this::removeOld);
        } catch (RuntimeException e) {
            log.debug("link preview cleanup failed for {}: {}", messageId, e.toString());
        }
    }

    LinkPreview fetchPreview(UUID messageId, String url) {
        try {
            Fetched page = follow(URI.create(url), MAX_HTML_BYTES);
            if (page == null || page.response.status() != 200 || page.response.body().length == 0) return null;
            String ct = page.response.contentType() == null ? "" : page.response.contentType().toLowerCase(Locale.ROOT);
            if (!ct.isEmpty() && !ct.contains("html")) return null;
            Og og = parseOg(decode(page.response.body(), page.response.contentType()), page.finalUri);
            if (og.title() == null && og.description() == null && og.image() == null) return null;
            String imageKey = og.image() == null ? null : storeImage(messageId, og.image());
            if (og.title() == null && og.description() == null && imageKey == null) return null;
            return new LinkPreview(messageId, url, og.title(), og.description(), og.siteName(), imageKey, Instant.now());
        } catch (IOException | RuntimeException e) {
            log.debug("link preview fetch failed for {}: {}", url, e.toString());
            return null;
        }
    }

    private record Fetched(URI finalUri, LinkFetcher.Response response) {}

    /** Редиректы вручную: каждый хоп снова идёт через fetcher (там проверка схемы и адреса). */
    private Fetched follow(URI start, long maxBytes) throws IOException {
        URI current = start;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            LinkFetcher.Response r = fetcher.fetch(current, maxBytes);
            if (r.status() >= 300 && r.status() < 400 && r.location() != null) {
                current = current.resolve(r.location().trim());
                continue;
            }
            return new Fetched(current, r);
        }
        return null;
    }

    private String storeImage(UUID messageId, String imageUrl) {
        try {
            Fetched img = follow(URI.create(imageUrl), MAX_IMAGE_BYTES);
            if (img == null || img.response.status() != 200 || img.response.truncated()) return null;
            byte[] bytes = img.response.body();
            if (bytes.length == 0 || sniffImageType(bytes) == null) return null;
            String key = "link-previews/" + messageId + "/" + UUID.randomUUID();
            fileStorage.put(key, new ByteArrayInputStream(bytes), bytes.length);
            return key;
        } catch (IOException | RuntimeException e) {
            log.debug("link preview image failed for {}: {}", imageUrl, e.toString());
            return null;
        }
    }

    private void removeOld(LinkPreview p) {
        repository.deleteByMessageId(p.messageId());
        if (p.imageStorageKey() != null) {
            try { fileStorage.delete(p.imageStorageKey()); } catch (RuntimeException ignored) { }
        }
    }

    public Optional<LinkPreview> find(UUID messageId) { return repository.findByMessageId(messageId); }

    /** Батч для ленты (без N+1). */
    public Map<UUID, LinkPreview> findAll(Collection<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return new HashMap<>();
        return repository.findByMessageIds(messageIds);
    }

    /** Картинка превью сообщения (null — нет). */
    public ImageData image(UUID messageId) {
        LinkPreview p = repository.findByMessageId(messageId).orElse(null);
        if (p == null || p.imageStorageKey() == null) return null;
        try (var in = fileStorage.get(p.imageStorageKey())) {
            byte[] bytes = in.readAllBytes();
            String type = sniffImageType(bytes);
            return type == null ? null : new ImageData(bytes, type);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ---- чистые функции (тестируются напрямую) ----

    /** Первая http(s)-ссылка текста без хвостовой пунктуации; null — нет. */
    public static String firstUrl(String body) {
        if (body == null) return null;
        Matcher m = URL.matcher(body);
        while (m.find()) {
            String u = m.group();
            while (!u.isEmpty() && ".,;:!?)]}»".indexOf(u.charAt(u.length() - 1)) >= 0) u = u.substring(0, u.length() - 1);
            try {
                URI uri = URI.create(u);
                if (uri.getHost() != null && u.length() <= 2048) return u;
            } catch (IllegalArgumentException ignored) { }
        }
        return null;
    }

    public static Og parseOg(String html, URI base) {
        Map<String, String> meta = new HashMap<>();
        Matcher m = META.matcher(html);
        while (m.find()) {
            String key = null, content = null;
            Matcher a = ATTR.matcher(m.group());
            while (a.find()) {
                String name = a.group(1).toLowerCase(Locale.ROOT);
                String val = a.group(2) != null ? a.group(2) : a.group(3);
                if (name.equals("property") || name.equals("name")) { if (key == null) key = val.toLowerCase(Locale.ROOT); }
                else if (name.equals("content")) content = val;
            }
            if (key != null && content != null) meta.putIfAbsent(key, unescape(content).trim());
        }
        String title = firstNonBlank(meta.get("og:title"), meta.get("twitter:title"));
        if (title == null) {
            Matcher t = TITLE.matcher(html);
            if (t.find()) title = unescape(t.group(1)).replaceAll("\\s+", " ").trim();
        }
        String desc = firstNonBlank(meta.get("og:description"), meta.get("twitter:description"), meta.get("description"));
        String site = meta.get("og:site_name");
        String image = firstNonBlank(meta.get("og:image"), meta.get("og:image:url"), meta.get("twitter:image"));
        if (image != null) {
            try {
                URI resolved = base.resolve(image);
                String s = resolved.getScheme();
                image = (s != null && (s.equalsIgnoreCase("http") || s.equalsIgnoreCase("https"))) ? resolved.toString() : null;
            } catch (IllegalArgumentException e) {
                image = null;
            }
        }
        return new Og(cut(blankToNull(title), MAX_TITLE), cut(blankToNull(desc), MAX_DESCRIPTION),
                cut(blankToNull(site), 256), image);
    }

    /** Тип по сигнатуре (SVG и прочее отбрасываем): png/jpeg/gif/webp. */
    public static String sniffImageType(byte[] b) {
        if (b == null || b.length < 12) return null;
        if ((b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if ((b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) return "image/jpeg";
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "image/gif";
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private static String decode(byte[] body, String contentType) {
        Charset cs = StandardCharsets.UTF_8;
        String probe = contentType;
        if (probe == null || !CHARSET.matcher(probe).find()) {
            probe = new String(body, 0, Math.min(body.length, 2048), StandardCharsets.ISO_8859_1);
        }
        Matcher m = CHARSET.matcher(probe);
        if (m.find()) {
            try { cs = Charset.forName(m.group(1)); } catch (RuntimeException ignored) { }
        }
        return new String(body, cs);
    }

    private static String unescape(String s) {
        return s.replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&");
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v;
        return null;
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static String cut(String s, int max) { return s == null || s.length() <= max ? s : s.substring(0, max); }
}
