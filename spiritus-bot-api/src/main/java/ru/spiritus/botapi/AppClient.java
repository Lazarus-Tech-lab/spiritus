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
    public record Sent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, String replyMarkup, Instant editedAt) {}

    /** Команда бота (setMyCommands/getMyCommands). */
    public record Command(String command, String description) {}

    private final RestClient http;
    private final String secret;
    private final ObjectMapper json;

    public AppClient(RestClient.Builder builder, ObjectMapper json,
                     @Value("${spiritus.app.url:http://spiritus-app:8080}") String url,
                     @Value("${spiritus.app.internal-secret:}") String secret) {
        this.http = builder.baseUrl(url).build();
        this.secret = secret == null ? "" : secret;
        this.json = json;
    }

    public Sent sendMessage(UUID botUserId, UUID chatId, String text) {
        return sendMessage(botUserId, chatId, text, null, null);
    }

    public Sent sendMessage(UUID botUserId, UUID chatId, String text, String replyMarkup, UUID replyToMessageId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("chatId", chatId.toString());
        body.put("text", text);
        if (replyMarkup != null) body.put("replyMarkup", replyMarkup);
        if (replyToMessageId != null) body.put("replyToMessageId", replyToMessageId.toString());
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

    public void deleteMessage(UUID botUserId, UUID chatId, UUID messageId) {
        call(HttpMethod.DELETE, "/internal/bots/" + botUserId + "/messages/" + messageId + "?chatId=" + chatId, null, Void.class);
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

    private static String commandsUri(UUID bot, String scope, UUID chatId, String language) {
        StringBuilder sb = new StringBuilder("/internal/bots/").append(bot).append("/commands?scope=").append(scope);
        if (chatId != null) sb.append("&chatId=").append(chatId);
        if (language != null && !language.isBlank()) {
            sb.append("&language=").append(java.net.URLEncoder.encode(language, java.nio.charset.StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private <T> T call(HttpMethod method, String uri, Object body, Class<T> type) {
        return call(method, uri, body, (raw) -> type == Void.class || raw.isBlank() ? null : read(raw, type));
    }

    private <T> T call(HttpMethod method, String uri, Object body, TypeReference<T> type) {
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

    private <T> T call(HttpMethod method, String uri, Object body, java.util.function.Function<String, T> parse) {
        if (secret.isBlank()) throw new BotApiException(500, "Internal Server Error: internal API not configured");
        try {
            RestClient.RequestBodySpec spec = http.method(method).uri(uri).header(HEADER, secret);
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

    private BotApiException map(int code, String body) {
        String message = "";
        try {
            JsonNode n = json.readTree(body);
            if (n != null && n.path("message").isTextual()) message = n.get("message").asText();
        } catch (java.io.IOException ignored) {
            // тело не JSON — описание остаётся пустым
        }
        return switch (code) {
            case 403 -> new BotApiException(403, "Forbidden: " + (message.isBlank() ? "bot can't send messages to this chat" : message));
            case 404 -> BotApiException.badRequest("chat not found");
            case 400 -> BotApiException.badRequest(message.isBlank() ? "invalid request" : message);
            default -> new BotApiException(500, "Internal Server Error");
        };
    }
}
