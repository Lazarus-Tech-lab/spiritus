package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** #319: паки своих смайликов — вид EMOJI. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EmojiPackIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    @Test
    void emojiPackKind() throws Exception {
        JsonNode auth = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"emojiowner\",\"displayName\":\"E\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String bearer = "Bearer " + auth.get("accessToken").asText();
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Мои смайлы\",\"kind\":\"EMOJI\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("EMOJI"));
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Стикеры\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("STICKER"));
        mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"kind\":\"GIF\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/users/me/sticker-packs").header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.kind == 'EMOJI')]").exists());
    }

    // ---- #457: name / emojis / keywords / kind ----

    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private static int seq = 0;

    private String register() throws Exception {
        String u = "e457u" + (++seq) + System.nanoTime() % 100000;
        JsonNode auth = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u + "\",\"displayName\":\"E\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return "Bearer " + auth.get("accessToken").asText();
    }

    private String pack(String bearer, String kind) throws Exception {
        return objectMapper.readTree(mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"P\",\"kind\":\"" + kind + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private static boolean ffmpegAvailable() {
        for (String dir : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            if (new java.io.File(dir, "ffmpeg").canExecute()) return true;
        }
        return false;
    }

    private byte[] png() throws Exception {
        var img = new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private org.springframework.test.web.servlet.ResultActions upload(String bearer, String packId, String... params) throws Exception {
        var req = multipart("/api/sticker-packs/{packId}/stickers", packId)
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", png()))
                .header("Authorization", bearer);
        for (int i = 0; i + 1 < params.length; i += 2) req.param(params[i], params[i + 1]);
        return mockMvc.perform(req);
    }

    @Test
    void invalidName() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        String p = pack(b, "EMOJI");
        upload(b, p, "name", "a", "emojis", "😀").andExpect(status().isBadRequest());
        upload(b, p, "name", "bad name!", "emojis", "😀").andExpect(status().isBadRequest());
        upload(b, p, "name", "ok_name", "emojis", "😀").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("ok_name"));
    }

    @Test
    void duplicateNameCaseInsensitive() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        String p = pack(b, "EMOJI");
        upload(b, p, "name", "Smile", "emojis", "😀").andExpect(status().isCreated());
        upload(b, p, "name", "sMILE", "emojis", "😀").andExpect(status().isBadRequest());
    }

    @Test
    void sameNameOtherPackOk() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        upload(b, pack(b, "EMOJI"), "name", "smile", "emojis", "😀").andExpect(status().isCreated());
        upload(b, pack(b, "EMOJI"), "name", "smile", "emojis", "😀").andExpect(status().isCreated());
    }

    @Test
    void emojisRequired() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        String p = pack(b, "EMOJI");
        // без emojis/emoji в EMOJI-паке — 400 (запасного эмодзи нет, #481)
        upload(b, p, "name", "smile").andExpect(status().isBadRequest());
        // явно переданный невалидный (слишком длинный) эмодзи — по-прежнему 400
        upload(b, p, "name", "long", "emojis", "x".repeat(33)).andExpect(status().isBadRequest());
        // обычный стикер без emojis и без name — как раньше
        upload(b, pack(b, "STICKER")).andExpect(status().isCreated());
        // без name для EMOJI-пака — 400 (автогенерации нет)
        upload(b, p, "emojis", "😀", "emojis", "😁").andExpect(status().isBadRequest());
        // полный набор — 201, размер смайлика 100x100
        upload(b, p, "name", "full", "emojis", "😀", "emojis", "😁").andExpect(status().isCreated())
                .andExpect(jsonPath("$.width").value(100))
                .andExpect(jsonPath("$.height").value(100))
                .andExpect(jsonPath("$.emoji").value("😀"))
                .andExpect(jsonPath("$.emojis[1]").value("😁"));
    }

    @Test
    void keywordsValidation() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        String p = pack(b, "STICKER");
        upload(b, p, "keywords", "x").andExpect(status().isBadRequest());
        upload(b, p, "keywords", "cat", "keywords", "CAT", "keywords", "dog").andExpect(status().isCreated())
                .andExpect(jsonPath("$.keywords.length()").value(2));
    }

    @Test
    void updateSticker() throws Exception { updateStickerMeta(); }

    @Test
    void updateStickerMeta() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(ffmpegAvailable());
        String b = register();
        String other = register();
        String p = pack(b, "EMOJI");
        String sid = objectMapper.readTree(upload(b, p, "name", "first", "emojis", "😀").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        mockMvc.perform(patch("/api/sticker-packs/{p}/stickers/{s}", p, sid).header("Authorization", b)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"second\",\"emojis\":[\"😎\",\"😀\"],\"keywords\":[\"cool\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("second"))
                .andExpect(jsonPath("$.emoji").value("😎"))
                .andExpect(jsonPath("$.emojis.length()").value(2))
                .andExpect(jsonPath("$.keywords[0]").value("cool"));
        // null = не менять
        mockMvc.perform(patch("/api/sticker-packs/{p}/stickers/{s}", p, sid).header("Authorization", b)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"keywords\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("second"));
        mockMvc.perform(patch("/api/sticker-packs/{p}/stickers/{s}", p, sid).header("Authorization", b)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"emojis\":[]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/sticker-packs/{p}/stickers/{s}", p, sid).header("Authorization", other)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"hacked\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void kindFilter() throws Exception {
        String b = register();
        String emojiPack = pack(b, "EMOJI");
        String stickerPack = pack(b, "STICKER");
        mockMvc.perform(get("/api/users/me/sticker-packs").param("kind", "EMOJI").header("Authorization", b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(emojiPack));
        mockMvc.perform(get("/api/sticker-packs").param("kind", "STICKER").header("Authorization", b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + stickerPack + "')]").exists())
                .andExpect(jsonPath("$[?(@.id == '" + emojiPack + "')]").doesNotExist());
        mockMvc.perform(get("/api/sticker-packs").param("kind", "GIF").header("Authorization", b))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/users/me/sticker-packs").param("kind", "GIF").header("Authorization", b))
                .andExpect(status().isBadRequest());
    }

    @Test
    void legacyEmojiReadAsList() throws Exception {
        String b = register();
        String p = pack(b, "STICKER");
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO stickers (id, pack_id, storage_key, content_type, size_bytes, width, height, emoji, sort_order, created_at) "
                        + "VALUES (?, ?, 'stickers/legacy.webp', 'image/webp', 1, 512, 512, '🙂', 0, CURRENT_TIMESTAMP)",
                id, UUID.fromString(p));
        mockMvc.perform(get("/api/sticker-packs/{p}", p).header("Authorization", b))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stickers[0].emoji").value("🙂"))
                .andExpect(jsonPath("$.stickers[0].emojis[0]").value("🙂"))
                .andExpect(jsonPath("$.stickers[0].keywords.length()").value(0));
    }
}
