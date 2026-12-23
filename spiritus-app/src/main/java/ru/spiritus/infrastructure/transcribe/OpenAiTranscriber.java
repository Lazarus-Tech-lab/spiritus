package ru.spiritus.infrastructure.transcribe;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.TranscriberPort;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/**
 * #371: OpenAI-совместимый сервис распознавания (Whisper, faster-whisper-server, LocalAI, OpenAI и т.п.):
 * POST {url}/audio/transcriptions multipart (file, model[, language]) → {"text": "..."}. Адрес пустой — выключено.
 */
@Component
public class OpenAiTranscriber implements TranscriberPort {
    private final String url;
    private final String apiKey;
    private final String model;
    private final String language;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();

    public OpenAiTranscriber(@Value("${spiritus.transcribe.url:}") String url,
                             @Value("${spiritus.transcribe.api-key:}") String apiKey,
                             @Value("${spiritus.transcribe.model:whisper-1}") String model,
                             @Value("${spiritus.transcribe.language:}") String language) {
        this.url = url == null ? "" : url.trim().replaceAll("/+$", "");
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null || model.isBlank() ? "whisper-1" : model.trim();
        this.language = language == null ? "" : language.trim();
    }

    @Override public boolean enabled() { return !url.isEmpty(); }

    @Override
    public String transcribe(byte[] audio, String fileName, String contentType) {
        if (!enabled()) throw new IllegalStateException("transcription is not configured");
        String boundary = "----spiritus" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        part(body, boundary, "model", model);
        if (!language.isEmpty()) part(body, boundary, "language", language);
        write(body, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + (fileName == null || fileName.isBlank() ? "voice.m4a" : fileName.replace("\"", "")) + "\"\r\nContent-Type: "
                + (contentType == null ? "application/octet-stream" : contentType) + "\r\n\r\n");
        body.writeBytes(audio);
        write(body, "\r\n--" + boundary + "--\r\n");
        HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url + "/audio/transcriptions"))
                .timeout(Duration.ofMinutes(5))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        if (!apiKey.isEmpty()) req.header("Authorization", "Bearer " + apiKey);
        try {
            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() / 100 != 2) throw new IllegalStateException("transcriber HTTP " + res.statusCode());
            String text = json.readTree(res.body()).path("text").asText("");
            return text.strip();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("transcriber unavailable: " + e.getMessage(), e);
        }
    }

    private static void part(ByteArrayOutputStream out, String boundary, String name, String value) {
        write(out, "--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n");
    }

    private static void write(ByteArrayOutputStream out, String s) { out.writeBytes(s.getBytes(StandardCharsets.UTF_8)); }
}
