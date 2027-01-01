package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** #714: клиент внутреннего API spiritus-app ({@code /internal/bots/**}, общий секрет в заголовке). */
@Component
public class AppClient {
    static final String HEADER = "X-Spiritus-Internal-Secret";

    /** Ответ app на отправку: chatSeq = message_id Bot API. */
    public record Sent(UUID messageId, UUID chatId, long chatSeq, Instant createdAt) {}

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
        if (secret.isBlank()) throw new BotApiException(500, "Internal Server Error: internal API not configured");
        try {
            return http.post().uri("/internal/bots/{bot}/messages", botUserId)
                    .header(HEADER, secret).contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("chatId", chatId.toString(), "text", text))
                    .exchange((req, res) -> {
                        int code = res.getStatusCode().value();
                        String body = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                        if (code == 201 || code == 200) return json.readValue(body, Sent.class);
                        throw map(code, body);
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
