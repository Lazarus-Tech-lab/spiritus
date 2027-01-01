package ru.spiritus.botapi;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.util.Map;

/**
 * Параметры метода: query-строка, form-urlencoded, multipart (текстовые части) или JSON-тело — всё сводится к одному
 * объекту. Значения из form/multipart — строки; структурные поля (allowed_updates, results) разбираются как JSON.
 */
public final class Params {
    private final ObjectNode values;
    private final ObjectMapper json;

    private Params(ObjectNode values, ObjectMapper json) {
        this.values = values;
        this.json = json;
    }

    public static Params of(HttpServletRequest req, ObjectMapper json) {
        ObjectNode n = json.createObjectNode();
        for (Map.Entry<String, String[]> e : req.getParameterMap().entrySet()) {
            if (e.getValue().length > 0) n.put(e.getKey(), e.getValue()[0]);
        }
        String ct = req.getContentType();
        if (ct != null && ct.toLowerCase().contains("json")) {
            try {
                JsonNode body = json.readTree(req.getInputStream());
                if (body != null && body.isObject()) body.fields().forEachRemaining(f -> n.set(f.getKey(), f.getValue()));
                else if (body != null && !body.isMissingNode() && !body.isNull()) throw BotApiException.badRequest("can't parse JSON object");
            } catch (JsonProcessingException e) {
                throw BotApiException.badRequest("can't parse JSON object");
            } catch (IOException e) {
                throw BotApiException.badRequest("can't read request body");
            }
        }
        return new Params(n, json);
    }

    public static Params ofJson(ObjectNode values, ObjectMapper json) {
        return new Params(values, json);
    }

    public boolean has(String name) {
        JsonNode v = values.get(name);
        return v != null && !v.isNull();
    }

    public String text(String name) {
        JsonNode v = values.get(name);
        if (v == null || v.isNull()) return null;
        return v.isValueNode() ? v.asText() : v.toString();
    }

    public Long longValue(String name) {
        JsonNode v = values.get(name);
        if (v == null || v.isNull()) return null;
        if (v.isIntegralNumber()) return v.asLong();
        if (v.isTextual()) {
            try {
                return Long.parseLong(v.asText().trim());
            } catch (NumberFormatException ignored) {
                // падаем ниже
            }
        }
        throw BotApiException.badRequest("field \"" + name + "\" must be an integer");
    }

    public boolean bool(String name) {
        JsonNode v = values.get(name);
        if (v == null || v.isNull()) return false;
        return v.isBoolean() ? v.asBoolean() : "true".equalsIgnoreCase(v.asText());
    }

    /** Поле как JSON-значение: строка из form разбирается как JSON; null — поля нет. */
    public JsonNode node(String name) {
        JsonNode v = values.get(name);
        if (v == null || v.isNull()) return null;
        if (!v.isTextual()) return v;
        try {
            return json.readTree(v.asText());
        } catch (JsonProcessingException e) {
            throw BotApiException.badRequest("can't parse field \"" + name + "\" as JSON");
        }
    }

    /** Файл из multipart (#735): содержимое, имя и тип, как прислал клиент. */
    public record Upload(byte[] bytes, String fileName, String contentType) {}

    /** Файловая часть multipart целиком в памяти (размер режет spring.servlet.multipart, 50 МБ) или null, если части нет. */
    public static Upload partFile(HttpServletRequest req, String name) {
        String ct = req.getContentType();
        if (ct == null || !ct.toLowerCase().contains("multipart")) return null;
        try {
            jakarta.servlet.http.Part part = req.getPart(name);
            if (part == null || part.getSubmittedFileName() == null) return null;
            return new Upload(part.getInputStream().readAllBytes(), part.getSubmittedFileName(), part.getContentType());
        } catch (IOException | jakarta.servlet.ServletException | IllegalStateException e) {
            throw BotApiException.badRequest("can't read multipart part \"" + name + "\"");
        }
    }

    /** Содержимое файловой части multipart (UTF-8) или null, если запрос не multipart / части нет. */
    public static String partText(HttpServletRequest req, String name) {
        String ct = req.getContentType();
        if (ct == null || !ct.toLowerCase().contains("multipart")) return null;
        try {
            jakarta.servlet.http.Part part = req.getPart(name);
            if (part == null) return null;
            if (part.getSize() > 1_000_000) throw BotApiException.badRequest("file \"" + name + "\" is too big");
            return new String(part.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException | jakarta.servlet.ServletException | IllegalStateException e) {
            throw BotApiException.badRequest("can't read multipart part \"" + name + "\"");
        }
    }
}
