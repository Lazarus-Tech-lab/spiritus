package ru.spiritus.botapi;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** #714: клиент внутреннего API spiritus-app ({@code /internal/bots/**}, общий секрет в заголовке). */
@Component
public class AppClient {
    static final String HEADER = "X-Spiritus-Internal-Secret";

    /** Ответ app на отправку/правку: chatSeq = message_id Bot API; replyMarkup — JSON кнопок как сохранён. */
    public record Sent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, String replyMarkup, Instant editedAt,
                       List<File> attachments, Long topicThreadNum) {
        public Sent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, String replyMarkup, Instant editedAt,
                    List<File> attachments) {
            this(messageId, chatId, chatSeq, createdAt, replyMarkup, editedAt, attachments, null);
        }

        public Sent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, String replyMarkup, Instant editedAt) {
            this(messageId, chatId, chatSeq, createdAt, replyMarkup, editedAt, List.of(), null);
        }
    }

    /** Файл бота (#735): fileId — id вложения (file_id Bot API), kind — IMAGE/AUDIO/VIDEO/VOICE/VIDEO_MESSAGE/DOCUMENT/STICKER. */
    public record File(UUID fileId, String kind, String fileName, String contentType, long sizeBytes, Integer durationSec) {}

    /** Имя и описания бота (#735). */
    public record Profile(String name, String description, String shortDescription) {}

    /** Содержимое файла для /file/bot<token>/<path>. */
    public record FileContent(byte[] body, String contentType) {}

    /** Команда бота (setMyCommands/getMyCommands). */
    public record Command(String command, String description) {}

    /** #698: участник чата — id пользователя и статус creator/administrator/member/left. */
    public record Member(UUID userId, String status, Restrictions restrictions) {
        public Member(UUID userId, String status) { this(userId, status, null); }
    }

    /** #752: действующие ограничения участника (status restricted); untilDate null — навсегда. */
    public record Restrictions(boolean canSendMessages, boolean canSendMedia, boolean canSendPolls,
                               boolean canSendOther, java.time.Instant untilDate) {}

    public record MemberCount(long count) {}

    /** #749: опрос и ответ sendPoll. */
    public record PollOption(String text, long votes) {}
    public record Poll(UUID id, String question, boolean multiple, boolean anonymous, boolean closed, long voters,
                       List<PollOption> options) {}
    public record PollSent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, Poll poll, Long topicThreadNum) {}

    private final RestClient http;
    private final String secret;
    private final String base;
    private final ObjectMapper json;

    public AppClient(RestClient.Builder builder, ObjectMapper json,
                     @Value("${spiritus.app.url:http://spiritus-app:8080}") String url,
                     @Value("${spiritus.app.internal-secret:}") String secret) {
        this.base = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.http = builder.baseUrl(url).build();
        this.secret = secret == null ? "" : secret;
        this.json = json;
    }

    public Sent sendMessage(UUID botUserId, UUID chatId, String text) {
        return sendMessage(botUserId, chatId, text, null, null);
    }

    public Sent sendMessage(UUID botUserId, UUID chatId, String text, String replyMarkup, UUID replyToMessageId) {
        return sendMessage(botUserId, chatId, text, replyMarkup, replyToMessageId, List.of());
    }

    /** text — подпись, если есть файлы (fileIds — id вложений: загруженных или известных боту). */
    public Sent sendMessage(UUID botUserId, UUID chatId, String text, String replyMarkup, UUID replyToMessageId,
                            List<UUID> fileIds) {
        return sendMessage(botUserId, chatId, text, replyMarkup, replyToMessageId, fileIds, null);
    }

    /** #750: topicId — тема форума (null — General/обычный чат). */
    public Sent sendMessage(UUID botUserId, UUID chatId, String text, String replyMarkup, UUID replyToMessageId,
                            List<UUID> fileIds, UUID topicId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chatId", chatId.toString());
        if (text != null) body.put("text", text);
        if (fileIds != null && !fileIds.isEmpty()) body.put("attachmentIds", fileIds.stream().map(UUID::toString).toList());
        if (replyMarkup != null) body.put("replyMarkup", replyMarkup);
        if (replyToMessageId != null) body.put("replyToMessageId", replyToMessageId.toString());
        if (topicId != null) body.put("topicId", topicId.toString());
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/messages", body, Sent.class);
    }

    /** text == null при markupOnly; replyMarkup == null — кнопки снимаются. */
    public Sent editMessage(UUID botUserId, UUID chatId, UUID messageId, String text, String replyMarkup, boolean markupOnly) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chatId", chatId.toString());
        body.put("markupOnly", markupOnly);
        if (text != null) body.put("text", text);
        if (replyMarkup != null) body.put("replyMarkup", replyMarkup);
        return call(HttpMethod.PATCH, "/internal/bots/" + botUserId + "/messages/" + messageId, body, Sent.class);
    }

    public Sent forward(UUID botUserId, UUID chatId, UUID fromChatId, UUID messageId) {
        return forward(botUserId, chatId, fromChatId, messageId, null);
    }

    public Sent forward(UUID botUserId, UUID chatId, UUID fromChatId, UUID messageId, UUID topicId) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (topicId != null) body.put("topicId", topicId.toString());
        body.put("chatId", chatId.toString());
        body.put("fromChatId", fromChatId.toString());
        body.put("messageId", messageId.toString());
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/messages/forward", body, Sent.class);
    }

    /** caption == null и !replaceCaption — текст источника без изменений. */
    public Sent copy(UUID botUserId, UUID chatId, UUID fromChatId, UUID messageId, boolean replaceCaption, String caption,
                     String replyMarkup, UUID replyToMessageId) {
        return copy(botUserId, chatId, fromChatId, messageId, replaceCaption, caption, replyMarkup, replyToMessageId, null);
    }

    public Sent copy(UUID botUserId, UUID chatId, UUID fromChatId, UUID messageId, boolean replaceCaption, String caption,
                     String replyMarkup, UUID replyToMessageId, UUID topicId) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (topicId != null) body.put("topicId", topicId.toString());
        body.put("chatId", chatId.toString());
        body.put("fromChatId", fromChatId.toString());
        body.put("messageId", messageId.toString());
        body.put("replaceCaption", replaceCaption);
        if (caption != null) body.put("caption", caption);
        if (replyMarkup != null) body.put("replyMarkup", replyMarkup);
        if (replyToMessageId != null) body.put("replyToMessageId", replyToMessageId.toString());
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/messages/copy", body, Sent.class);
    }

    public Profile getProfile(UUID botUserId) {
        return call(HttpMethod.GET, "/internal/bots/" + botUserId + "/profile", null, Profile.class);
    }

    /** field: name | description | short_description. */
    public void setProfile(UUID botUserId, String field, String value) {
        String key = field.equals("short_description") ? "shortDescription" : field;
        call(HttpMethod.PUT, "/internal/bots/" + botUserId + "/profile", Map.of(key, value), Profile.class);
    }

    // ---- файлы (#735) ----

    public File upload(UUID botUserId, byte[] content, String fileName, String kind, String contentType, Integer duration) {
        if (secret.isBlank()) throw new BotApiException(500, "Internal Server Error: internal API not configured");
        try {
            return http.post().uri("/internal/bots/" + botUserId + "/files").header(HEADER, secret)
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .headers(h -> {
                        h.set("X-File-Name", java.net.URLEncoder.encode(fileName == null ? "file" : fileName, java.nio.charset.StandardCharsets.UTF_8));
                        if (kind != null) h.set("X-Kind", kind);
                        if (contentType != null && !contentType.isBlank()) h.set("X-Content-Type", contentType);
                        if (duration != null) h.set("X-Duration", duration.toString());
                    })
                    .body(content)
                    .exchange((req, res) -> {
                        int code = res.getStatusCode().value();
                        String text = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        if (code >= 200 && code < 300) return read(text, File.class);
                        throw map(code, text);
                    });
        } catch (BotApiException e) {
            throw e;
        } catch (RestClientException | java.io.UncheckedIOException e) {
            throw new BotApiException(500, "Internal Server Error: Spiritus is unavailable");
        }
    }

    public File uploadByUrl(UUID botUserId, String url, String kind, Integer duration) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("url", url);
        if (kind != null) body.put("kind", kind);
        if (duration != null) body.put("durationSec", duration);
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/files/url", body, File.class);
    }

    /** Метаданные файла; чужой/неизвестный -> 400 wrong file_id. */
    public File file(UUID botUserId, UUID fileId) {
        return call(HttpMethod.GET, "/internal/bots/" + botUserId + "/files/" + fileId, null, File.class);
    }

    public FileContent fileContent(UUID botUserId, UUID fileId) {
        if (secret.isBlank()) throw new BotApiException(500, "Internal Server Error: internal API not configured");
        try {
            return http.get().uri("/internal/bots/" + botUserId + "/files/" + fileId + "/content").header(HEADER, secret)
                    .exchange((req, res) -> {
                        int code = res.getStatusCode().value();
                        byte[] bytes = res.getBody().readAllBytes();
                        if (code >= 200 && code < 300) {
                            return new FileContent(bytes, res.getHeaders().getContentType() == null
                                    ? "application/octet-stream" : res.getHeaders().getContentType().toString());
                        }
                        throw map(code, new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
                    });
        } catch (BotApiException e) {
            throw e;
        } catch (RestClientException | java.io.UncheckedIOException e) {
            throw new BotApiException(500, "Internal Server Error: Spiritus is unavailable");
        }
    }

    public Member member(UUID botUserId, UUID chatId, UUID userId) {
        return call(HttpMethod.GET, "/internal/bots/" + botUserId + "/chats/" + chatId + "/members/" + userId, null, Member.class);
    }

    public List<Member> admins(UUID botUserId, UUID chatId) {
        return call(HttpMethod.GET, "/internal/bots/" + botUserId + "/chats/" + chatId + "/admins", null,
                new TypeReference<List<Member>>() {});
    }

    public long memberCount(UUID botUserId, UUID chatId) {
        MemberCount c = call(HttpMethod.GET, "/internal/bots/" + botUserId + "/chats/" + chatId + "/member-count", null, MemberCount.class);
        return c == null ? 0 : c.count();
    }

    public PollSent sendPoll(UUID botUserId, UUID chatId, String question, List<String> options, boolean multiple,
                             boolean anonymous, UUID replyToMessageId) {
        return sendPoll(botUserId, chatId, question, options, multiple, anonymous, replyToMessageId, null);
    }

    public PollSent sendPoll(UUID botUserId, UUID chatId, String question, List<String> options, boolean multiple,
                             boolean anonymous, UUID replyToMessageId, UUID topicId) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (topicId != null) body.put("topicId", topicId.toString());
        body.put("chatId", chatId.toString());
        body.put("question", question);
        body.put("options", options);
        body.put("multiple", multiple);
        body.put("anonymous", anonymous);
        if (replyToMessageId != null) body.put("replyToMessageId", replyToMessageId.toString());
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/polls", body, PollSent.class);
    }

    public Poll stopPoll(UUID botUserId, UUID chatId, UUID messageId) {
        return call(HttpMethod.POST, "/internal/bots/" + botUserId + "/messages/" + messageId + "/poll/close?chatId=" + chatId,
                null, Poll.class);
    }

    public void setReaction(UUID botUserId, UUID chatId, UUID messageId, String emoji) {
        call(HttpMethod.PUT, "/internal/bots/" + botUserId + "/messages/" + messageId + "/reaction",
                Map.of("chatId", chatId.toString(), "emoji", emoji), Void.class);
    }

    public void removeReaction(UUID botUserId, UUID chatId, UUID messageId) {
        call(HttpMethod.DELETE, "/internal/bots/" + botUserId + "/messages/" + messageId + "/reaction?chatId=" + chatId,
                null, Void.class);
    }

    public void deleteMessage(UUID botUserId, UUID chatId, UUID messageId) {
        call(HttpMethod.DELETE, "/internal/bots/" + botUserId + "/messages/" + messageId + "?chatId=" + chatId, null, Void.class);
    }

    /** #748: banChatMember; until == null — навсегда. */
    public void ban(UUID botUserId, UUID chatId, UUID userId, java.time.Instant until) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId.toString());
        if (until != null) body.put("untilDate", until.toString());
        call(HttpMethod.POST, "/internal/bots/" + botUserId + "/chats/" + chatId + "/bans", body, Void.class);
    }

    /** #752: restrictChatMember; права уже свёрнуты до четырёх групп; until == null — навсегда. */
    public void restrict(UUID botUserId, UUID chatId, UUID userId, Restrictions r) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", userId.toString());
        body.put("canSendMessages", r.canSendMessages());
        body.put("canSendMedia", r.canSendMedia());
        body.put("canSendPolls", r.canSendPolls());
        body.put("canSendOther", r.canSendOther());
        if (r.untilDate() != null) body.put("untilDate", r.untilDate().toString());
        call(HttpMethod.POST, "/internal/bots/" + botUserId + "/chats/" + chatId + "/restrictions", body, Void.class);
    }

    public void unban(UUID botUserId, UUID chatId, UUID userId, boolean onlyIfBanned) {
        call(HttpMethod.DELETE, "/internal/bots/" + botUserId + "/chats/" + chatId + "/bans/" + userId
                + "?onlyIfBanned=" + onlyIfBanned, null, Void.class);
    }

    public void pin(UUID botUserId, UUID chatId, long chatSeq) {
        call(HttpMethod.PUT, "/internal/bots/" + botUserId + "/chats/" + chatId + "/pin", Map.of("chatSeq", chatSeq), Void.class);
    }

    /** chatSeq == null — снять текущее закреплённое. */
    public void unpin(UUID botUserId, UUID chatId, Long chatSeq) {
        call(HttpMethod.DELETE, "/internal/bots/" + botUserId + "/chats/" + chatId + "/pin"
                + (chatSeq == null ? "" : "?chatSeq=" + chatSeq), null, Void.class);
    }

    public void typing(UUID botUserId, UUID chatId) {
        call(HttpMethod.POST, "/internal/bots/" + botUserId + "/typing", Map.of("chatId", chatId.toString()), Void.class);
    }

    public List<Command> getCommands(UUID botUserId, String scope, UUID chatId, String language) {
        return call(HttpMethod.GET, commandsUri(botUserId, scope, chatId, language), null, new TypeReference<List<Command>>() {});
    }

    public void setCommands(UUID botUserId, String scope, UUID chatId, String language, List<Command> commands) {
        call(HttpMethod.PUT, commandsUri(botUserId, scope, chatId, language), Map.of("commands", commands), Void.class);
    }

    public void deleteCommands(UUID botUserId, String scope, UUID chatId, String language) {
        call(HttpMethod.DELETE, commandsUri(botUserId, scope, chatId, language), null, Void.class);
    }

    /** Адрес собирается через UriComponentsBuilder: language вида «a%b» доходит до app как есть (кодируется один раз). */
    private java.net.URI commandsUri(UUID bot, String scope, UUID chatId, String language) {
        org.springframework.web.util.UriComponentsBuilder b = org.springframework.web.util.UriComponentsBuilder
                .fromUriString(base).path("/internal/bots/{bot}/commands").queryParam("scope", scope);
        if (chatId != null) b.queryParam("chatId", chatId);
        if (language != null && !language.isBlank()) b.queryParam("language", language);
        return b.buildAndExpand(bot).encode().toUri();
    }

    private <T> T call(HttpMethod method, Object uri, Object body, Class<T> type) {
        return call(method, uri, body, (raw) -> type == Void.class || raw.isBlank() ? null : read(raw, type));
    }

    private <T> T call(HttpMethod method, Object uri, Object body, TypeReference<T> type) {
        return call(method, uri, body, (raw) -> {
            try {
                return json.readValue(raw, type);
            } catch (java.io.IOException e) {
                throw new BotApiException(500, "Internal Server Error");
            }
        });
    }

    private <T> T read(String raw, Class<T> type) {
        try {
            return json.readValue(raw, type);
        } catch (java.io.IOException e) {
            throw new BotApiException(500, "Internal Server Error");
        }
    }

    private <T> T call(HttpMethod method, Object uri, Object body, java.util.function.Function<String, T> parse) {
        if (secret.isBlank()) throw new BotApiException(500, "Internal Server Error: internal API not configured");
        try {
            RestClient.RequestBodySpec spec = uri instanceof java.net.URI u
                    ? http.method(method).uri(u).header(HEADER, secret)
                    : http.method(method).uri((String) uri).header(HEADER, secret);
            if (body != null) spec = spec.contentType(MediaType.APPLICATION_JSON).body(body);
            return spec.exchange((req, res) -> {
                int code = res.getStatusCode().value();
                String text = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (code >= 200 && code < 300) return parse.apply(text);
                throw map(code, text);
            });
        } catch (BotApiException e) {
            throw e;
        } catch (RestClientException | java.io.UncheckedIOException e) {
            throw new BotApiException(500, "Internal Server Error: Spiritus is unavailable");
        }
    }

    /** #750: ошибки app про тему -> Telegram «message thread not found» (чат не форум, чужая/удалённая тема). */
    private static final java.util.Set<String> THREAD_ERRORS = java.util.Set.of(
            "chat is not a forum", "topicId does not belong to this chat", "topicId is not allowed for comments");

    private BotApiException map(int code, String body) {
        String message = "";
        try {
            JsonNode n = json.readTree(body);
            if (n != null && n.path("message").isTextual()) message = n.get("message").asText();
        } catch (java.io.IOException ignored) {
            // тело не JSON — описание остаётся пустым
        }
        return switch (code) {
            case 403 -> message.equals("topic is closed") ? BotApiException.badRequest("TOPIC_CLOSED")
                    : message.startsWith("not enough rights") ? BotApiException.badRequest("not enough rights to manage the chat")
                    : new BotApiException(403, "Forbidden: " + (message.isBlank() ? "bot can't send messages to this chat" : message));
            case 404 -> BotApiException.badRequest("chat not found");
            case 413 -> BotApiException.badRequest("file is too big");
            case 400 -> BotApiException.badRequest(message.isBlank() ? "invalid request"
                    : THREAD_ERRORS.contains(message) ? "message thread not found" : message);
            default -> new BotApiException(500, "Internal Server Error");
        };
    }
}
