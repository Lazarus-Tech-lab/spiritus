package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

/** #735: вложения Spiritus -> поля Telegram Message (photo/document/voice/video/audio/sticker/video_note); file_id = id вложения. */
final class BotMedia {
    private BotMedia() {}

    /** Telegram-поле по виду вложения (IMAGE -> photo). */
    static String field(String kind, boolean asSticker) {
        if (kind == null) return "document";
        return switch (kind) {
            case "IMAGE" -> asSticker ? "sticker" : "photo";
            case "STICKER" -> "sticker";
            case "AUDIO" -> "audio";
            case "VIDEO" -> "video";
            case "VOICE" -> "voice";
            case "VIDEO_MESSAGE" -> "video_note";
            default -> "document";
        };
    }

    /** Объект Telegram для одного файла; размеры картинок/видео Spiritus не хранит — width/height = 0. */
    static void put(ObjectNode m, List<AppClient.File> files, boolean asSticker) {
        if (files == null || files.isEmpty()) return;
        AppClient.File f = files.get(0); // несколько вложений человека: боту отдаётся первое
        String id = f.fileId().toString();
        String field = field(f.kind(), asSticker);
        ObjectNode o;
        if (field.equals("photo")) {
            ArrayNode arr = m.putArray("photo");
            o = arr.addObject();
        } else {
            o = m.putObject(field);
        }
        o.put("file_id", id);
        o.put("file_unique_id", id.replace("-", ""));
        int duration = f.durationSec() == null ? 0 : f.durationSec();
        switch (field) {
            case "photo" -> {
                o.put("width", 0);
                o.put("height", 0);
                o.put("file_size", f.sizeBytes());
            }
            case "sticker" -> {
                o.put("type", "regular");
                o.put("width", 512);
                o.put("height", 512);
                o.put("is_animated", false);
                o.put("is_video", f.contentType() != null && f.contentType().contains("webm"));
                o.put("file_size", f.sizeBytes());
            }
            case "voice" -> {
                o.put("duration", duration);
                o.put("mime_type", f.contentType());
                o.put("file_size", f.sizeBytes());
            }
            case "video_note" -> {
                o.put("length", 0);
                o.put("duration", duration);
                o.put("file_size", f.sizeBytes());
            }
            case "video" -> {
                o.put("width", 0);
                o.put("height", 0);
                o.put("duration", duration);
                o.put("file_name", f.fileName());
                o.put("mime_type", f.contentType());
                o.put("file_size", f.sizeBytes());
            }
            case "audio" -> {
                o.put("duration", duration);
                o.put("file_name", f.fileName());
                o.put("mime_type", f.contentType());
                o.put("file_size", f.sizeBytes());
            }
            default -> {
                o.put("file_name", f.fileName());
                o.put("mime_type", f.contentType());
                o.put("file_size", f.sizeBytes());
            }
        }
    }

    /** Вложения из события bot.update.message (поле attachments); нет поля — пусто (старые версии app). */
    static List<AppClient.File> fromEvent(JsonNode attachments) {
        if (attachments == null || !attachments.isArray()) return List.of();
        java.util.ArrayList<AppClient.File> out = new java.util.ArrayList<>();
        for (JsonNode a : attachments) {
            try {
                out.add(new AppClient.File(UUID.fromString(a.path("fileId").asText()), a.path("kind").asText("DOCUMENT"),
                        a.path("fileName").asText("file"), a.path("contentType").asText("application/octet-stream"),
                        a.path("sizeBytes").asLong(0), a.path("durationSec").isNumber() ? a.get("durationSec").asInt() : null));
            } catch (IllegalArgumentException ignored) {
                // битое вложение пропускаем
            }
        }
        return out;
    }
}
