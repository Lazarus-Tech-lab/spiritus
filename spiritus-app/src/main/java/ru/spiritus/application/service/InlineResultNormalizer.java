package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * #700: нормализация результатов inline-ответа бота. Неизвестные типы и результаты без обязательных полей
 * отбрасываются (клиенту не уходят), результатов не больше {@link #MAX_RESULTS}. Класс чистый, без Spring.
 *
 * <p>Внутренний формат результата (очередь {@code bot-inline-answers}): {@code type, id, title?, description?,
 * replyMarkup?}; article — {@code message:{text, replyMarkup?}}; photo/gif — {@code attachmentId,
 * thumbAttachmentId?, width?, height?, caption?}; document — {@code attachmentId, thumbAttachmentId?, caption?};
 * sticker — {@code stickerId}. Файлы — только вложения самого бота (проверяет {@link InlineService}), внешних URL нет.
 */
public final class InlineResultNormalizer {
    public static final int MAX_RESULTS = 50;
    public static final int MAX_ID = 64;
    public static final int MAX_TITLE = 256;
    public static final int MAX_DESCRIPTION = 512;
    public static final int MAX_CAPTION = 1024;
    public static final int MAX_TEXT = MessageService.MAX_BODY_LENGTH;
    public static final int MAX_MARKUP_LENGTH = 4096;
    public static final Set<String> TYPES = Set.of("article", "photo", "gif", "document", "sticker");

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Результат после проверки формата; ненужные для типа поля — null. */
    public record Result(String type, String id, String title, String description, JsonNode replyMarkup,
                         String text, JsonNode messageReplyMarkup,
                         UUID attachmentId, UUID thumbAttachmentId, UUID stickerId,
                         Integer width, Integer height, String caption,
                         String fileName, String mimeType, Long sizeBytes) {
        /** Есть ли что отдать на {@code .../preview}: стикер, миниатюра, фото/гиф (сам файл). */
        public boolean hasPreview() {
            return thumbAttachmentId != null || stickerId != null || type.equals("photo") || type.equals("gif");
        }

        /** #715: после чтения из JSON-хранилища явный null у JsonNode приходит как NullNode — приводим к Java null. */
        public Result withoutNullNodes() {
            boolean a = replyMarkup != null && replyMarkup.isNull();
            boolean b = messageReplyMarkup != null && messageReplyMarkup.isNull();
            if (!a && !b) return this;
            return new Result(type, id, title, description, a ? null : replyMarkup, text, b ? null : messageReplyMarkup,
                    attachmentId, thumbAttachmentId, stickerId, width, height, caption, fileName, mimeType, sizeBytes);
        }

        public Result withThumb(UUID thumb) {
            return new Result(type, id, title, description, replyMarkup, text, messageReplyMarkup, attachmentId, thumb,
                    stickerId, width, height, caption, fileName, mimeType, sizeBytes);
        }

        public Result withFile(String fileName, String mimeType, long sizeBytes) {
            return new Result(type, id, title, description, replyMarkup, text, messageReplyMarkup, attachmentId,
                    thumbAttachmentId, stickerId, width, height, caption, fileName, mimeType, sizeBytes);
        }
    }

    private InlineResultNormalizer() {}

    public static List<Result> normalize(List<JsonNode> raw) {
        List<Result> out = new ArrayList<>();
        if (raw == null) return out;
        Set<String> ids = new HashSet<>();
        for (JsonNode node : raw) {
            if (out.size() >= MAX_RESULTS) break;
            Result r = normalizeOne(node);
            if (r != null && ids.add(r.id())) out.add(r);
        }
        return out;
    }

    static Result normalizeOne(JsonNode n) {
        if (n == null || !n.isObject()) return null;
        String type = text(n, "type", 16);
        String id = text(n, "id", MAX_ID);
        if (type == null || id == null || !TYPES.contains(type)) return null;
        String title = clip(text(n, "title", Integer.MAX_VALUE), MAX_TITLE);
        String description = clip(text(n, "description", Integer.MAX_VALUE), MAX_DESCRIPTION);
        JsonNode markup = markup(n.get("replyMarkup"));
        switch (type) {
            case "article": {
                JsonNode msg = n.get("message");
                if (msg == null || !msg.isObject()) return null;
                String body = text(msg, "text", MAX_TEXT);
                if (body == null) return null;
                return new Result(type, id, title, description, markup, body, markup(msg.get("replyMarkup")),
                        null, uuid(n, "thumbAttachmentId"), null, null, null, null, null, null, null);
            }
            case "photo":
            case "gif":
            case "document": {
                UUID attachment = uuid(n, "attachmentId");
                if (attachment == null) return null;
                boolean doc = type.equals("document");
                return new Result(type, id, title, description, markup, null, null, attachment,
                        uuid(n, "thumbAttachmentId"), null,
                        doc ? null : dimension(n, "width"), doc ? null : dimension(n, "height"),
                        clip(text(n, "caption", Integer.MAX_VALUE), MAX_CAPTION), null, null, null);
            }
            default: { // sticker
                UUID sticker = uuid(n, "stickerId");
                if (sticker == null) return null;
                return new Result(type, id, title, description, markup, null, null, null, null, sticker,
                        null, null, null, null, null, null);
            }
        }
    }

    /** Разметка допустима только inline_keyboard (кнопки под сообщением); иначе игнорируется. */
    static JsonNode markup(JsonNode n) {
        if (n == null || !n.isObject() || !n.path("inline_keyboard").isArray()) return null;
        try {
            return JSON.writeValueAsString(n).length() > MAX_MARKUP_LENGTH ? null : n;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private static String text(JsonNode n, String field, int max) {
        JsonNode v = n.get(field);
        if (v == null || !v.isTextual()) return null;
        String s = v.asText().trim();
        return s.isEmpty() || s.length() > max ? null : s;
    }

    private static String clip(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static UUID uuid(JsonNode n, String field) {
        String s = text(n, field, 36);
        if (s == null) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Integer dimension(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v != null && v.isInt() && v.asInt() > 0 && v.asInt() <= 10_000 ? v.asInt() : null;
    }
}
