package ru.spiritus.application.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** #700: неизвестные типы и результаты без обязательных полей отбрасываются, максимум 50 результатов. */
class InlineResultNormalizerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode n(String json) {
        try {
            return JSON.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<InlineResultNormalizer.Result> norm(String... items) {
        List<JsonNode> raw = new ArrayList<>();
        for (String i : items) raw.add(n(i));
        return InlineResultNormalizer.normalize(raw);
    }

    @Test
    void validResultsOfAllTypes() {
        String att = UUID.randomUUID().toString();
        String stk = UUID.randomUUID().toString();
        var out = norm(
                "{\"type\":\"article\",\"id\":\"a\",\"title\":\"T\",\"message\":{\"text\":\"hi\",\"replyMarkup\":{\"inline_keyboard\":[[{\"text\":\"x\",\"callback_data\":\"y\"}]]}}}",
                "{\"type\":\"photo\",\"id\":\"p\",\"attachmentId\":\"" + att + "\",\"width\":10,\"height\":20,\"caption\":\"c\"}",
                "{\"type\":\"gif\",\"id\":\"g\",\"attachmentId\":\"" + att + "\"}",
                "{\"type\":\"document\",\"id\":\"d\",\"attachmentId\":\"" + att + "\",\"width\":5}",
                "{\"type\":\"sticker\",\"id\":\"s\",\"stickerId\":\"" + stk + "\"}");
        assertEquals(5, out.size());
        assertEquals("hi", out.get(0).text());
        assertNotNull(out.get(0).messageReplyMarkup());
        assertEquals(10, out.get(1).width());
        assertEquals("c", out.get(1).caption());
        assertNull(out.get(3).width()); // у документа размеров нет
        assertEquals(UUID.fromString(stk), out.get(4).stickerId());
        assertTrue(out.get(1).hasPreview());
        assertFalse(out.get(3).hasPreview());
        assertFalse(out.get(0).hasPreview());
    }

    @Test
    void invalidResultsDropped() {
        String att = UUID.randomUUID().toString();
        var out = norm(
                "{\"type\":\"video\",\"id\":\"v\",\"attachmentId\":\"" + att + "\"}",          // неизвестный тип
                "{\"type\":\"article\",\"id\":\"a1\"}",                                         // нет message
                "{\"type\":\"article\",\"id\":\"a2\",\"message\":{\"text\":\"  \"}}",          // пустой текст
                "{\"type\":\"article\",\"id\":\"a3\",\"message\":{\"text\":\"" + "x".repeat(4097) + "\"}}", // длинный
                "{\"type\":\"photo\",\"id\":\"p1\"}",                                           // нет attachmentId
                "{\"type\":\"photo\",\"id\":\"p2\",\"attachmentId\":\"not-a-uuid\"}",         // не UUID
                "{\"type\":\"sticker\",\"id\":\"s1\"}",                                         // нет stickerId
                "{\"type\":\"article\",\"message\":{\"text\":\"no id\"}}",                      // нет id
                "{\"type\":\"article\",\"id\":\"" + "i".repeat(65) + "\",\"message\":{\"text\":\"long id\"}}",
                "\"just a string\"",
                "{\"type\":\"article\",\"id\":\"ok\",\"message\":{\"text\":\"ok\"}}");
        assertEquals(1, out.size());
        assertEquals("ok", out.get(0).id());
    }

    @Test
    void markupOnlyInlineKeyboard() {
        var out = norm("{\"type\":\"article\",\"id\":\"a\",\"replyMarkup\":{\"keyboard\":[[\"x\"]]},\"message\":{\"text\":\"t\"}}");
        assertEquals(1, out.size());
        assertNull(out.get(0).replyMarkup());
    }

    @Test
    void atMostFiftyAndUniqueIds() {
        List<JsonNode> raw = new ArrayList<>();
        for (int i = 0; i < 80; i++) raw.add(n("{\"type\":\"article\",\"id\":\"r" + i + "\",\"message\":{\"text\":\"t\"}}"));
        assertEquals(InlineResultNormalizer.MAX_RESULTS, InlineResultNormalizer.normalize(raw).size());
        var dup = norm("{\"type\":\"article\",\"id\":\"same\",\"message\":{\"text\":\"1\"}}",
                "{\"type\":\"article\",\"id\":\"same\",\"message\":{\"text\":\"2\"}}");
        assertEquals(1, dup.size());
        assertEquals("1", dup.get(0).text());
        assertTrue(InlineResultNormalizer.normalize(null).isEmpty());
    }
}
