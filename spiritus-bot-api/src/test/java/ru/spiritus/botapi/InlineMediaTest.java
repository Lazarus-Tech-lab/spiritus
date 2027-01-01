package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #740: медиа-результаты answerInlineQuery (gif/photo/document по URL и file_id) -> вложения бота в очереди app. */
class InlineMediaTest extends AbstractAppStubTest {
    private JsonNode answer(String results) throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(post("/bot" + TOKEN + "/answerInlineQuery").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"inline_query_id\":\"" + id + "\",\"results\":" + results + "}"))
                .andExpect(status().isOk());
        ArgumentCaptor<Object> body = ArgumentCaptor.forClass(Object.class);
        verify(rabbit).convertAndSend(eq("bot-inline-answers"), body.capture());
        return json.valueToTree(body.getValue()).get("results");
    }

    @Test
    void cachedFileIdsAndUrlsBecomeBotAttachments() throws Exception {
        JsonNode r = answer("""
                [{"type":"document","id":"d1","title":"D","document_file_id":"%s"},
                 {"type":"gif","id":"g1","gif_url":"https://example.org/a.gif","thumbnail_url":"https://example.org/t.jpg",
                  "gif_width":64,"gif_height":48},
                 {"type":"mpeg4_gif","id":"g2","mpeg4_url":"https://example.org/a.mp4"},
                 {"type":"photo","id":"p1","photo_url":"https://example.org/a.jpg"},
                 {"type":"sticker","id":"s1","sticker_file_id":"%s"}]""".formatted(KNOWN, KNOWN));
        assertEquals(5, r.size());
        assertEquals("document", r.get(0).get("type").asText());
        assertEquals(KNOWN.toString(), r.get(0).get("attachmentId").asText());
        JsonNode gif = r.get(1);
        assertEquals("gif", gif.get("type").asText());
        assertEquals(UPLOADED.toString(), gif.get("attachmentId").asText());
        assertEquals(UPLOADED.toString(), gif.get("thumbAttachmentId").asText());
        assertEquals(64, gif.get("width").asInt());
        assertEquals(48, gif.get("height").asInt());
        assertEquals("gif", r.get(2).get("type").asText()); // mpeg4_gif -> gif
        assertEquals("photo", r.get(3).get("type").asText());
        assertEquals(KNOWN.toString(), r.get(4).get("stickerId").asText());
        // URL скачивает app (SafeHttpFetcher), а не bot-api
        assertTrue(CALLS.stream().anyMatch(c -> c.contains("/files/url") && c.contains("https://example.org/a.gif")));
    }

    @Test
    void unavailableFileDropsResultButNotThumb() throws Exception {
        urlError = "wrong HTTP URL";
        JsonNode r = answer("""
                [{"type":"gif","id":"g1","gif_url":"http://127.0.0.1/a.gif"},
                 {"type":"article","id":"a1","title":"T","input_message_content":{"message_text":"x"}}]""");
        assertEquals(1, r.size());
        assertEquals("a1", r.get(0).get("id").asText());
        assertFalse(r.get(0).has("attachmentId"));
    }
}
