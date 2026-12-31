package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Контракт: JSON ответов совпадает с records AnswerMessage в spiritus-app (BotCallbackAnswerListener / BotInlineAnswerListener). */
class AnswerPublishTest extends AbstractBotApiTest {
    @Test
    void answerCallbackQueryPublishesAppContract() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/bot" + TOKEN + "/answerCallbackQuery").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .param("callback_query_id", id.toString()).param("text", "Готово").param("show_alert", "true")
                        .param("url", "https://t.me/x"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(rabbit).convertAndSend(eq("bot-callback-answers"), body.capture());
        JsonNode j = json.valueToTree(body.getValue());
        assertEquals(java.util.Set.of("callbackId", "text", "showAlert", "url"), names(j));
        assertEquals(id.toString(), j.get("callbackId").asText());
        assertEquals("Готово", j.get("text").asText());
        assertTrue(j.get("showAlert").asBoolean());
        assertEquals("https://t.me/x", j.get("url").asText());
    }

    @Test
    void answerCallbackWithInvalidIdIs400AndNothingPublished() throws Exception {
        mvc.perform(post("/bot" + TOKEN + "/answerCallbackQuery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"callback_query_id\":\"not-a-uuid\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.ok").value(false));
        verify(rabbit, never()).convertAndSend(any(String.class), any(Object.class));
    }

    @Test
    void answerInlineQueryPublishesAppContract() throws Exception {
        UUID id = UUID.randomUUID();
        String content = """
                {"inline_query_id":"%s","cache_time":30,"is_personal":true,"next_offset":"10",
                 "switch_pm_text":"Войти","switch_pm_parameter":"login_1",
                 "results":[{"type":"article","id":"a1","title":"T","reply_markup":{"inline_keyboard":[[]]},
                             "input_message_content":{"message_text":"hello"}},
                            {"type":"sticker","id":"s1","sticker_id":"%s"}]}""".formatted(id, id);
        mvc.perform(post("/bot" + TOKEN + "/answerInlineQuery").contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value(true));
        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(rabbit).convertAndSend(eq("bot-inline-answers"), body.capture());
        JsonNode j = json.valueToTree(body.getValue());
        assertEquals(java.util.Set.of("queryId", "results", "cacheTime", "isPersonal", "nextOffset", "switchPm"), names(j));
        assertEquals(id.toString(), j.get("queryId").asText());
        assertEquals(30, j.get("cacheTime").asInt());
        assertTrue(j.get("isPersonal").asBoolean());
        assertEquals("10", j.get("nextOffset").asText());
        assertEquals("Войти", j.get("switchPm").get("text").asText());
        assertEquals("login_1", j.get("switchPm").get("startParameter").asText());
        JsonNode article = j.get("results").get(0);
        assertEquals("hello", article.get("message").get("text").asText());
        assertTrue(article.get("message").get("replyMarkup").get("inline_keyboard").isArray());
        assertEquals(id.toString(), j.get("results").get(1).get("stickerId").asText());
    }

    @Test
    void answerInlineQueryRequiresResultsArray() throws Exception {
        mvc.perform(post("/bot" + TOKEN + "/answerInlineQuery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inline_query_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest());
    }

    private static java.util.Set<String> names(JsonNode n) {
        java.util.Set<String> s = new java.util.HashSet<>();
        n.fieldNames().forEachRemaining(s::add);
        return s;
    }
}
