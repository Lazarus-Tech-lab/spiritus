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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #482: порядок установленных паков — новый в начало, PUT /api/sticker-packs/order, валидация. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StickerPackOrderIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;

    private static int seq = 0;

    private String register() throws Exception {
        String u = "o482u" + (++seq) + System.nanoTime() % 100000;
        JsonNode auth = objectMapper.readTree(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + u + "\",\"displayName\":\"O\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        return "Bearer " + auth.get("accessToken").asText();
    }

    private String pack(String bearer, String kind, boolean isPublic) throws Exception {
        return objectMapper.readTree(mockMvc.perform(post("/api/sticker-packs").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"P\",\"kind\":\"" + kind + "\",\"isPublic\":" + isPublic + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private List<String> mine(String bearer, String kind) throws Exception {
        JsonNode arr = objectMapper.readTree(mockMvc.perform(get("/api/users/me/sticker-packs?kind=" + kind)
                        .header("Authorization", bearer))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<String> ids = new ArrayList<>();
        arr.forEach(n -> ids.add(n.get("id").asText()));
        return ids;
    }

    private org.springframework.test.web.servlet.ResultActions order(String bearer, String kindParam, String ids) throws Exception {
        return mockMvc.perform(put("/api/sticker-packs/order" + kindParam).header("Authorization", bearer)
                .contentType(MediaType.APPLICATION_JSON).content("{\"packIds\":" + ids + "}"));
    }

    private static String json(List<String> ids) {
        return "[" + String.join(",", ids.stream().map(i -> "\"" + i + "\"").toList()) + "]";
    }

    @Test
    void newPackGoesFirstAndReorderWorks() throws Exception {
        String b = register();
        String a = pack(b, "STICKER", true);
        String c = pack(b, "STICKER", true);
        String d = pack(b, "STICKER", true);
        String e1 = pack(b, "EMOJI", true);
        assertEquals(List.of(d, c, a), mine(b, "STICKER"));

        order(b, "?kind=STICKER", json(List.of(a, d, c))).andExpect(status().isNoContent());
        assertEquals(List.of(a, d, c), mine(b, "STICKER"));
        assertEquals(List.of(e1), mine(b, "EMOJI"));

        // частичный список: не вошедшие — после, в прежнем порядке
        order(b, "?kind=STICKER", json(List.of(c))).andExpect(status().isNoContent());
        assertEquals(List.of(c, a, d), mine(b, "STICKER"));

        // новый пак — снова в начало
        String f = pack(b, "STICKER", true);
        assertEquals(List.of(f, c, a, d), mine(b, "STICKER"));

        // установка чужого публичного пака — тоже в начало
        String other = register();
        String pub = pack(other, "STICKER", true);
        mockMvc.perform(post("/api/sticker-packs/" + pub + "/install").header("Authorization", b)).andExpect(status().isOk());
        assertEquals(List.of(pub, f, c, a, d), mine(b, "STICKER"));
    }

    @Test
    void reorderValidation() throws Exception {
        String b = register();
        String a = pack(b, "STICKER", true);
        String e1 = pack(b, "EMOJI", true);
        String other = register();
        String foreign = pack(other, "STICKER", true); // не установлен у b

        order(b, "", json(List.of(a))).andExpect(status().isBadRequest());                       // нет kind
        order(b, "?kind=GIF", json(List.of(a))).andExpect(status().isBadRequest());              // неверный kind
        order(b, "?kind=STICKER", json(List.of(a, a))).andExpect(status().isBadRequest());       // дубли
        order(b, "?kind=STICKER", json(List.of(foreign))).andExpect(status().isBadRequest());    // не установлен
        order(b, "?kind=STICKER", json(List.of(e1))).andExpect(status().isBadRequest());         // другой kind
        order(b, "?kind=STICKER", "null").andExpect(status().isBadRequest());                    // нет списка
        assertEquals(List.of(a), mine(b, "STICKER"));
    }
}
