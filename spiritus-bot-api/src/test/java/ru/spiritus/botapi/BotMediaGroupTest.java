package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockPart;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #750: sendMediaGroup: альбом - одно сообщение Spiritus с N вложениями, ответ - массив Message с общим message_id. */
class BotMediaGroupTest extends AbstractAppStubTest {
    private static MockPart part(String name, String fileName, String type) {
        MockPart p = new MockPart(name, fileName, new byte[]{1, 2, 3});
        p.getHeaders().setContentType(org.springframework.http.MediaType.parseMediaType(type));
        return p;
    }

    private static String post(java.util.List<String> calls) {
        return calls.stream().filter(c -> c.startsWith("POST /internal/bots/" + BOT + "/messages ")).findFirst().orElseThrow();
    }

    @Test
    void attachGroupCreatesOneMessageWithOrderedAttachments() throws Exception {
        uniqueUploads = true;
        mvc.perform(multipart("/bot" + TOKEN + "/sendMediaGroup")
                        .part(part("p1", "1.png", "image/png")).part(part("p2", "2.png", "image/png"))
                        .part(part("p3", "3.png", "image/png"))
                        .param("chat_id", "333")
                        .param("media", "[{\"type\":\"photo\",\"media\":\"attach://p1\"},"
                                + "{\"type\":\"photo\",\"media\":\"attach://p2\",\"caption\":\"<b>hi</b>\",\"parse_mode\":\"HTML\"},"
                                + "{\"type\":\"photo\",\"media\":\"attach://p3\",\"caption\":\"ignored\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(3))
                .andExpect(jsonPath("$.result[0].message_id").value(50))
                .andExpect(jsonPath("$.result[1].message_id").value(50))
                .andExpect(jsonPath("$.result[2].message_id").value(50))
                .andExpect(jsonPath("$.result[0].media_group_id").value("50"))
                .andExpect(jsonPath("$.result[2].media_group_id").value("50"))
                .andExpect(jsonPath("$.result[0].photo[0].file_id").value("00000000-0000-0000-0000-000000010001"))
                .andExpect(jsonPath("$.result[1].photo[0].file_id").value("00000000-0000-0000-0000-000000010002"))
                .andExpect(jsonPath("$.result[2].photo[0].file_id").value("00000000-0000-0000-0000-000000010003"))
                .andExpect(jsonPath("$.result[0].caption").doesNotExist())
                .andExpect(jsonPath("$.result[1].caption").value("hi"))
                .andExpect(jsonPath("$.result[1].caption_entities[0].type").value("bold"))
                .andExpect(jsonPath("$.result[2].caption").doesNotExist());
        assertEquals(3, CALLS.stream().filter(c -> c.startsWith("UPLOAD IMAGE")).count());
        String msg = post(CALLS);
        assertEquals(1, CALLS.stream().filter(c -> c.startsWith("POST /internal/bots/" + BOT + "/messages ")).count());
        assertTrue(msg.contains("\"text\":\"**hi**\""), msg);
        int a = msg.indexOf("00000000-0000-0000-0000-000000010001");
        int b = msg.indexOf("00000000-0000-0000-0000-000000010002");
        int c = msg.indexOf("00000000-0000-0000-0000-000000010003");
        assertTrue(a > 0 && a < b && b < c, msg);
    }

    @Test
    void urlAndFileIdSourcesAreAccepted() throws Exception {
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"document\",\"media\":\"" + KNOWN + "\"},"
                + "{\"type\":\"document\",\"media\":\"https://example.com/a.pdf\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].document.file_id").value(KNOWN.toString()))
                .andExpect(jsonPath("$.result[1].document.file_id").value(UPLOADED.toString()));
        assertTrue(CALLS.get(0).startsWith("GET /internal/bots/" + BOT + "/files/" + KNOWN), CALLS.get(0));
        assertTrue(CALLS.get(1).contains("/files/url") && CALLS.get(1).contains("\"kind\":\"DOCUMENT\""), CALLS.get(1));
    }

    @Test
    void clonedFileIdIsMatchedByPosition() throws Exception {
        cloneKnownOnSend = true;
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"document\",\"media\":\"" + KNOWN + "\"},"
                + "{\"type\":\"document\",\"media\":\"https://example.com/a.pdf\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.length()").value(2))
                .andExpect(jsonPath("$.result[0].document.file_id").value(CLONED.toString()))
                .andExpect(jsonPath("$.result[1].document.file_id").value(UPLOADED.toString()));
    }

    @Test
    void photoAndVideoMayBeMixed() throws Exception {
        lastKind = "VIDEO";
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"},"
                + "{\"type\":\"video\",\"media\":\"https://e.com/b.mp4\"}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.length()").value(2));
        assertTrue(CALLS.get(0).contains("\"kind\":\"IMAGE\""), CALLS.get(0));
        assertTrue(CALLS.get(1).contains("\"kind\":\"VIDEO\""), CALLS.get(1));
    }

    @Test
    void wrongNumberOfItems() throws Exception {
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.startsWith("Bad Request: wrong number of media")));
        StringBuilder many = new StringBuilder("[");
        for (int i = 0; i < 11; i++) many.append(i == 0 ? "" : ",").append("{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"}");
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":" + many + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.startsWith("Bad Request: wrong number of media")));
        call("sendMediaGroup", "{\"chat_id\":333}").andExpect(status().isBadRequest());
        assertTrue(CALLS.isEmpty(), CALLS.toString());
    }

    @Test
    void documentAndAudioCannotBeMixed() throws Exception {
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"document\",\"media\":\"https://e.com/a.pdf\"},"
                + "{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: document can be grouped only with documents"));
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"audio\",\"media\":\"https://e.com/a.mp3\"},"
                + "{\"type\":\"video\",\"media\":\"https://e.com/a.mp4\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: audio can be grouped only with audio"));
        assertTrue(CALLS.isEmpty(), CALLS.toString());
    }

    @Test
    void unknownTypeAndMissingAttach() throws Exception {
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"sticker\",\"media\":\"https://e.com/a.png\"},"
                + "{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.containsString("wrong type of the media")));
        mvc.perform(multipart("/bot" + TOKEN + "/sendMediaGroup").part(part("p1", "1.png", "image/png"))
                        .param("chat_id", "333")
                        .param("media", "[{\"type\":\"photo\",\"media\":\"attach://p1\"},{\"type\":\"photo\",\"media\":\"attach://nope\"}]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file identifier/HTTP URL specified"));
        limiter.reset();
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"photo\",\"media\":\"nonsense\"},"
                + "{\"type\":\"photo\",\"media\":\"https://e.com/a.png\"}]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file identifier/HTTP URL specified"));
    }

    @Test
    void oneCallConsumesOneRateLimitSlot() throws Exception {
        // личный чат: 1 сообщение в секунду. Альбом из 3 элементов проходит, т.е. лимит списан один раз.
        uniqueUploads = true;
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"photo\",\"media\":\"https://e.com/1.png\"},"
                + "{\"type\":\"photo\",\"media\":\"https://e.com/2.png\"},{\"type\":\"photo\",\"media\":\"https://e.com/3.png\"}]}")
                .andExpect(status().isOk());
        call("sendMediaGroup", "{\"chat_id\":333,\"media\":[{\"type\":\"photo\",\"media\":\"https://e.com/1.png\"},"
                + "{\"type\":\"photo\",\"media\":\"https://e.com/2.png\"}]}")
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void replyToMessageIsPassed() throws Exception {
        UUID replyTo = UUID.randomUUID();
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 9)", replyTo, CHAT);
        call("sendMediaGroup", "{\"chat_id\":333,\"reply_to_message_id\":9,\"media\":["
                + "{\"type\":\"photo\",\"media\":\"https://e.com/1.png\"},{\"type\":\"photo\",\"media\":\"https://e.com/2.png\"}]}")
                .andExpect(status().isOk());
        assertTrue(post(CALLS).contains("\"replyToMessageId\":\"" + replyTo + "\""), post(CALLS));
    }
}
