package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.service.MessageService;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Интеграционный сценарий v4: стикерпаки (реальная конвертация), SECRET-чаты, read-receipts, cleanup, статус медиа-обработки. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class V4FlowIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MessageService messageService;

    private record Auth(String token, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(String t) { return "Bearer " + t; }

    private Auth register(String username) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode body = json(r);
        return new Auth(body.get("accessToken").asText(), body.get("id").asText());
    }

    private byte[] tinyPng() throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    /** Стикеры конвертируются настоящим ffmpeg — без него в PATH сценарий помечается пропущенным (в CI ffmpeg ставится). */
    private static boolean ffmpegAvailable() {
        for (String dir : System.getenv("PATH").split(java.io.File.pathSeparator)) {
            if (new java.io.File(dir, "ffmpeg").canExecute()) return true;
        }
        return false;
    }

    @Test
    void stickerPackFlow() throws Exception {
        Assumptions.assumeTrue(ffmpegAvailable(), "ffmpeg not found in PATH — skipping sticker conversion flow");
        Auth owner = register("v4sowner");
        Auth other = register("v4sother");

        MvcResult packRes = mockMvc.perform(post("/api/sticker-packs")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Cats\",\"description\":\"cute\",\"isPublic\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.installedByMe").value(true))
                .andExpect(jsonPath("$.stickerCount").value(0))
                .andReturn();
        String packId = json(packRes).get("id").asText();

        MockMultipartFile png = new MockMultipartFile("file", "cat.png", "image/png", tinyPng());
        MvcResult stickerRes = mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                        .file(png).param("emoji", "cat")
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.width").value(512))
                .andExpect(jsonPath("$.height").value(512))
                .andExpect(jsonPath("$.contentType").value("image/webp"))
                .andReturn();
        String stickerId = json(stickerRes).get("id").asText();

        // #13: редактор на Android сохраняет WebP с прозрачностью — принимаем и его (реальный ffmpeg)
        byte[] webp = Base64.getDecoder().decode("UklGRhwAAABXRUJQVlA4TA8AAAAvD8ADEAcQ/Y/+BSKi/wEA");
        mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                        .file(new MockMultipartFile("file", "sticker.webp", "image/webp", webp))
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/webp"));

        // посторонние форматы (JPEG) по-прежнему не принимаем
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0};
        mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                        .file(new MockMultipartFile("file", "x.jpg", "image/jpeg", jpeg))
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("err_validation"));

        // Стикер (WebP с альфой) доступен любому авторизованному для публичного пака
        MvcResult content = mockMvc.perform(get("/api/sticker-packs/{packId}/stickers/{stickerId}/content", packId, stickerId)
                        .header("Authorization", bearer(other.token())))
                .andExpect(status().isOk()).andReturn();
        byte[] webpBytes = content.getResponse().getContentAsByteArray();
        assertTrue(webpBytes.length > 12 && (webpBytes[0] & 0xFF) == 'R' && (webpBytes[1] & 0xFF) == 'I'
                && (webpBytes[8] & 0xFF) == 'W' && (webpBytes[11] & 0xFF) == 'P', "expected WebP (RIFF....WEBP)");

        // приватный пак чужому недоступен
        MvcResult privRes = mockMvc.perform(post("/api/sticker-packs")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Priv4\",\"isPublic\":false}"))
                .andExpect(status().isCreated()).andReturn();
        String privId = json(privRes).get("id").asText();
        mockMvc.perform(get("/api/sticker-packs/{packId}", privId)
                        .header("Authorization", bearer(other.token())))
                .andExpect(status().isNotFound());

        // установка публичного пака и отправка стикера в DIRECT
        mockMvc.perform(post("/api/sticker-packs/{packId}/install", packId)
                        .header("Authorization", bearer(other.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.installedByMe").value(true));
        MvcResult chatRes = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + other.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        String chatId = json(chatRes).get("id").asText();
        MvcResult sent = mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(other.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stickerId\":\"" + stickerId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.stickerPackId").value(packId))
                .andExpect(jsonPath("$.attachments[0].kind").value("STICKER"))
                .andReturn();
        String attachmentId = json(sent).get("attachments").get(0).get("id").asText();

        // soft-delete пака: снапшот в сообщении продолжает отдаваться
        mockMvc.perform(delete("/api/sticker-packs/{packId}", packId)
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/attachments/{id}/content", attachmentId)
                        .header("Authorization", bearer(other.token())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/sticker-packs/{packId}", packId)
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isNotFound());
    }

    /** GIF принимается и превращается в WebP; многокадровый GIF — в анимированный WebP (VP8X + флаг Animation). */
    @Test
    void stickerWebmFlowConvertsToAnimatedWebp() throws Exception {
        Assumptions.assumeTrue(ffmpegAvailable(), "ffmpeg not found in PATH — skipping webm conversion flow");
        Auth owner = register("v4wowner");
        MvcResult packRes = mockMvc.perform(post("/api/sticker-packs")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Webm\",\"isPublic\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String packId = json(packRes).get("id").asText();
        // VP9 с альфой, как видеостикеры Telegram (генерируем настоящим ffmpeg)
        java.nio.file.Path webm = java.nio.file.Files.createTempFile("sp-anim", ".webm");
        try {
            Process gen = new ProcessBuilder("ffmpeg", "-y", "-f", "lavfi",
                    "-i", "testsrc=duration=0.6:size=64x64:rate=5",
                    "-vf", "format=yuva420p", "-c:v", "libvpx-vp9", "-auto-alt-ref", "0", webm.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            assertTrue(gen.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) && gen.exitValue() == 0,
                    "ffmpeg must generate the test webm");
            MvcResult res = mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                            .file(new MockMultipartFile("file", "anim.webm", "video/webm",
                                    java.nio.file.Files.readAllBytes(webm)))
                            .header("Authorization", bearer(owner.token())))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.contentType").value("image/webp"))
                    .andReturn();
            assertTrue(json(res).get("sizeBytes").asLong() > 0);
        } finally {
            java.nio.file.Files.deleteIfExists(webm);
        }
    }

    @Test
    void stickerGifFlowConvertsToAnimatedWebp() throws Exception {
        Assumptions.assumeTrue(ffmpegAvailable(), "ffmpeg not found in PATH — skipping gif conversion flow");
        Auth owner = register("v4gowner");

        MvcResult packRes = mockMvc.perform(post("/api/sticker-packs")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Gifs\",\"isPublic\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String packId = json(packRes).get("id").asText();

        // однокадровый GIF (пишет JDK ImageIO) -> WebP
        java.awt.image.BufferedImage frame = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        ByteArrayOutputStream single = new ByteArrayOutputStream();
        ImageIO.write(frame, "gif", single);
        mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                        .file(new MockMultipartFile("file", "single.gif", "image/gif", single.toByteArray()))
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentType").value("image/webp"));

        // многокадровый GIF (генерируем настоящим ffmpeg) -> анимированный WebP
        java.nio.file.Path animGif = java.nio.file.Files.createTempFile("sp-anim", ".gif");
        try {
            Process gen = new ProcessBuilder("ffmpeg", "-y", "-f", "lavfi",
                    "-i", "testsrc=duration=0.6:size=64x64:rate=5",
                    "-frames:v", "3", animGif.toString())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            assertTrue(gen.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) && gen.exitValue() == 0,
                    "ffmpeg must generate the test gif");

            MvcResult animRes = mockMvc.perform(multipart("/api/sticker-packs/{packId}/stickers", packId)
                            .file(new MockMultipartFile("file", "anim.gif", "image/gif",
                                    java.nio.file.Files.readAllBytes(animGif)))
                            .header("Authorization", bearer(owner.token())))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.contentType").value("image/webp"))
                    .andReturn();
            String animId = json(animRes).get("id").asText();

            MvcResult content = mockMvc.perform(get("/api/sticker-packs/{packId}/stickers/{id}/content", packId, animId)
                            .header("Authorization", bearer(owner.token())))
                    .andExpect(status().isOk()).andReturn();
            byte[] out = content.getResponse().getContentAsByteArray();
            assertTrue(out.length > 21, "converted webp too short");
            assertEquals("RIFF", new String(out, 0, 4, StandardCharsets.US_ASCII));
            assertEquals("WEBP", new String(out, 8, 4, StandardCharsets.US_ASCII));
            assertEquals("VP8X", new String(out, 12, 4, StandardCharsets.US_ASCII), "extended format expected");
            assertTrue((out[20] & 0x02) != 0, "VP8X animation flag must be set (animated webp)");
        } finally {
            java.nio.file.Files.deleteIfExists(animGif);
        }
    }

    @Test
    void secretAndReadReceiptsFlow() throws Exception {
        Auth a = register("v4secreta");
        Auth b = register("v4secretb");

        MvcResult chatRes = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("SECRET"))
                .andReturn();
        String secretId = json(chatRes).get("id").asText();
        MvcResult again = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        assertEquals(secretId, json(again).get("id").asText(), "SECRET chat must be idempotent by pair");

        mockMvc.perform(post("/api/chats/{chatId}/messages", secretId)
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Y2lwaGVy\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/chats/{chatId}/messages", secretId)
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Y2lwaGVy\",\"nonce\":\"abc123\",\"stickerId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden());
        MvcResult sent = mockMvc.perform(post("/api/chats/{chatId}/messages", secretId)
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Y2lwaGVy\",\"nonce\":\"abc123\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nonce").value("abc123"))
                .andReturn();
        String secretMessageId = json(sent).get("id").asText();
        Instant expiresAt = Instant.parse(json(sent).get("expiresAt").asText());
        assertTrue(expiresAt.isAfter(Instant.now().plusSeconds(23 * 3600)), "secret message must live ~24h");

        mockMvc.perform(get("/api/chats/{chatId}/messages/search", secretId)
                        .param("query", "cipher").header("Authorization", bearer(a.token())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/chats/{chatId}/messages", secretId)
                        .param("type", "LINKS").header("Authorization", bearer(a.token())))
                .andExpect(status().isBadRequest());

        // превью SECRET-чата в списке не содержит текста
        MvcResult list = mockMvc.perform(get("/api/chats").param("limit", "100")
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk()).andReturn();
        for (JsonNode chat : json(list).get("items")) {
            if (secretId.equals(chat.get("id").asText())) {
                assertTrue(chat.get("lastMessage").get("body").isNull(), "secret lastMessage preview must hide ciphertext");
            }
        }

        // read-receipts в DIRECT
        Auth c = register("v4readc");
        MvcResult direct = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + c.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        String directId = json(direct).get("id").asText();
        MvcResult msg = mockMvc.perform(post("/api/chats/{chatId}/messages", directId)
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"readable\"}"))
                .andExpect(status().isCreated()).andReturn();
        String messageId = json(msg).get("id").asText();

        mockMvc.perform(get("/api/chats/{chatId}/messages", directId)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].readCount").value(0))
                .andExpect(jsonPath("$.items[0].isReadByAll").value(false));
        mockMvc.perform(get("/api/chats/{chatId}/messages/{messageId}/read-receipts", directId, messageId)
                        .header("Authorization", bearer(c.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/chats/{chatId}/messages/{messageId}/read-receipts", directId, messageId)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readBy.length()").value(0))
                .andExpect(jsonPath("$.unreadBy[0].userId").value(c.userId()));

        mockMvc.perform(post("/api/chats/{chatId}/read", directId)
                        .header("Authorization", bearer(c.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/chats/{chatId}/messages", directId)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].readCount").value(1))
                .andExpect(jsonPath("$.items[0].isReadByAll").value(true));
        mockMvc.perform(get("/api/chats/{chatId}/messages/{messageId}/read-receipts", directId, messageId)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readBy[0].userId").value(c.userId()));
    }

    /** Range на скачивание вложения: 206-срез, суффикс, 416 вне файла, кривой заголовок → 200. */
    @Test
    void attachmentRangeContentFlow() throws Exception {
        Auth a = register("v4rangea");
        MockMultipartFile file = new MockMultipartFile("file", "range.txt", "text/plain",
                "0123456789".getBytes(StandardCharsets.UTF_8));
        MvcResult up = mockMvc.perform(multipart("/api/attachments").file(file)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isCreated()).andReturn();
        String id = json(up).get("id").asText();

        // полный ответ сообщает поддержку Range
        MvcResult full = mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isOk())
                .andExpect(header().string("Accept-Ranges", "bytes"))
                .andReturn();
        // #313: ETag и кэш клиента; повтор с If-None-Match — 304 без тела, без варианта — с проверкой (no-cache)
        String etag = full.getResponse().getHeader("ETag");
        org.junit.jupiter.api.Assertions.assertNotNull(etag);
        org.junit.jupiter.api.Assertions.assertTrue(full.getResponse().getHeader("Cache-Control").contains("no-cache"));
        MvcResult notModified = mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("If-None-Match", etag))
                .andExpect(status().isNotModified())
                .andReturn();
        assertEquals(0, notModified.getResponse().getContentAsByteArray().length);
        // другой ETag — полный ответ
        mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("If-None-Match", "\"other\""))
                .andExpect(status().isOk());

        // одиночный Range → 206 + Content-Range + ровно срез
        MvcResult part = mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("Range", "bytes=2-5"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string("Accept-Ranges", "bytes"))
                .andReturn();
        assertEquals("2345", part.getResponse().getContentAsString());
        assertEquals("bytes 2-5/10", part.getResponse().getHeader("Content-Range"));

        // суффиксный Range: последние 3 байта
        MvcResult suffix = mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("Range", "bytes=-3"))
                .andExpect(status().isPartialContent())
                .andReturn();
        assertEquals("789", suffix.getResponse().getContentAsString());
        assertEquals("bytes 7-9/10", suffix.getResponse().getHeader("Content-Range"));

        // Range вне файла → 416 + bytes */total
        mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("Range", "bytes=99-"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string("Content-Range", "bytes */10"));

        // кривой заголовок игнорируется (RFC) → обычный 200
        mockMvc.perform(get("/api/attachments/{id}/content", id)
                        .header("Authorization", bearer(a.token()))
                        .header("Range", "bytes=abc"))
                .andExpect(status().isOk());
    }

    @Test
    void mediaStatusAndSecretCleanupFlow() throws Exception {
        Auth a = register("v4mediaa");

        MockMultipartFile img = new MockMultipartFile("file", "p.png", "image/png",
                "PNG".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/attachments").file(img)
                        .header("Authorization", bearer(a.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("IMAGE"))
                .andExpect(jsonPath("$.processingStatus").value("QUEUED"));

        // истёкшее SECRET-сообщение удаляется cleanup'ом вместе с вложением
        Auth b = register("v4mediab");
        MvcResult secret = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        String secretChatId = json(secret).get("id").asText();
        UUID expiredId = UUID.randomUUID();
        jdbc.update("insert into messages(id, chat_id, sender_id, body, nonce, expires_at, created_at) values (?,?,?,?,?,?,?)",
                expiredId, UUID.fromString(secretChatId), UUID.fromString(a.userId()), "old-cipher", "n1",
                Timestamp.from(Instant.now().minusSeconds(3600)), Timestamp.from(Instant.now().minusSeconds(25 * 3600)));
        jdbc.update("insert into attachments(id, message_id, uploader_id, kind, file_name, content_type, size_bytes, storage_key, processing_status, created_at) values (?,?,?,?,?,?,?,?,?,?)",
                UUID.randomUUID(), expiredId, UUID.fromString(a.userId()), "DOCUMENT", "s.bin", "application/octet-stream",
                1L, "attachments/does-not-exist-secret", "QUEUED", Timestamp.from(Instant.now()));

        int deleted = messageService.cleanupExpiredSecretMessages();
        assertTrue(deleted >= 1);
        Integer remaining = jdbc.queryForObject("select count(*) from messages where id = ?", Integer.class, expiredId);
        assertEquals(0, remaining);
        Integer remainingAtt = jdbc.queryForObject("select count(*) from attachments where message_id = ?", Integer.class, expiredId);
        assertEquals(0, remainingAtt);
    }
}
