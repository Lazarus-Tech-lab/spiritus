package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #603: порядок стикеров пака (PUT .../stickers/order), замена картинки (PUT .../content), sortOrder = max+1. Нужен ffmpeg. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StickerOrderIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private static int seq = 0;

    private static boolean ffmpegAvailable() {
        for (String dir : System.getenv("PATH").split(java.io.File.pathSeparator)) {
            if (new java.io.File(dir, "ffmpeg").canExecute()) return true;
        }
        return false;
    }

    private static byte[] png(int rgb) throws Exception {
        BufferedImage img = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 8; x++) for (int y = 0; y < 8; y++) img.setRGB(x, y, 0xFF000000 | rgb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private String register() throws Exception {
        String u = "o603u" + (++seq) + System.nanoTime() % 100000;
        JsonNode auth = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u + "\",\"displayName\":\"O\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return "Bearer " + auth.get("accessToken").asText();
    }

    private JsonNode addSticker(String b, String packId) throws Exception {
        return objectMapper.readTree(mockMvc.perform(multipart("/api/sticker-packs/{p}/stickers", packId)
                        .file(new MockMultipartFile("file", "a.png", "image/png", png(0xFF0000)))
                        .header("Authorization", b))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private JsonNode detail(String b, String packId) throws Exception {
        return objectMapper.readTree(mockMvc.perform(get("/api/sticker-packs/{p}", packId).header("Authorization", b))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private List<String> ids(String b, String packId) throws Exception {
        List<String> out = new ArrayList<>();
        detail(b, packId).get("stickers").forEach(n -> out.add(n.get("id").asText()));
        return out;
    }

    private static String body(List<String> ids) {
        return "{\"stickerIds\":[" + String.join(",", ids.stream().map(i -> "\"" + i + "\"").toList()) + "]}";
    }

    private org.springframework.test.web.servlet.ResultActions order(String b, String packId, List<String> ids) throws Exception {
        return mockMvc.perform(put("/api/sticker-packs/{p}/stickers/order", packId).header("Authorization", b)
                .contentType(MediaType.APPLICATION_JSON).content(body(ids)));
    }

    @Test
    void reorderReplaceAndSortOrder() throws Exception {
        Assumptions.assumeTrue(ffmpegAvailable(), "ffmpeg not found in PATH");
        String b = register();
        String packId = objectMapper.readTree(mockMvc.perform(post("/api/sticker-packs").header("Authorization", b)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"P\",\"isPublic\":true}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String s1 = addSticker(b, packId).get("id").asText();
        String s2 = addSticker(b, packId).get("id").asText();
        String s3 = addSticker(b, packId).get("id").asText();
        assertEquals(List.of(s1, s2, s3), ids(b, packId));

        order(b, packId, List.of(s3, s1, s2)).andExpect(status().isNoContent());
        assertEquals(List.of(s3, s1, s2), ids(b, packId));

        // после удаления новый стикер — в конец (max+1), а не на место count
        mockMvc.perform(delete("/api/sticker-packs/{p}/stickers/{s}", packId, s1).header("Authorization", b))
                .andExpect(status().isNoContent());
        String s4 = addSticker(b, packId).get("id").asText();
        assertEquals(List.of(s3, s2, s4), ids(b, packId));

        // валидация и доступ
        order(b, packId, List.of(s2, s2)).andExpect(status().isBadRequest());
        order(b, packId, List.of(s1)).andExpect(status().isBadRequest());
        String stranger = register();
        order(stranger, packId, List.of(s2)).andExpect(status().isForbidden());

        // замена картинки: rev+1, порядок не меняется, чужому нельзя
        int revBefore = detail(b, packId).get("stickers").get(1).get("rev").asInt();
        byte[] oldBytes = mockMvc.perform(get("/api/sticker-packs/{p}/stickers/{s}/content", packId, s2).header("Authorization", b))
                .andReturn().getResponse().getContentAsByteArray();
        JsonNode replaced = objectMapper.readTree(mockMvc.perform(multipart(HttpMethod.PUT,
                                "/api/sticker-packs/{p}/stickers/{s}/content", packId, s2)
                        .file(new MockMultipartFile("file", "n.png", "image/png", png(0x0000FF)))
                        .header("Authorization", b))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(revBefore + 1, replaced.get("rev").asInt());
        assertEquals(s2, replaced.get("id").asText());
        byte[] newBytes = mockMvc.perform(get("/api/sticker-packs/{p}/stickers/{s}/content", packId, s2).header("Authorization", b))
                .andReturn().getResponse().getContentAsByteArray();
        assertNotEquals(Arrays.hashCode(oldBytes), Arrays.hashCode(newBytes));
        assertEquals(List.of(s3, s2, s4), ids(b, packId));
        mockMvc.perform(multipart(HttpMethod.PUT, "/api/sticker-packs/{p}/stickers/{s}/content", packId, s2)
                        .file(new MockMultipartFile("file", "n.png", "image/png", png(0x00FF00)))
                        .header("Authorization", stranger))
                .andExpect(status().isForbidden());
    }
}
