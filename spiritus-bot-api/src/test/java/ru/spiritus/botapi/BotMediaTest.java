package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockPart;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #735: sendPhoto/Document/Voice/Video/Audio/Sticker (multipart, file_id, URL), getFile и /file/bot. */
class BotMediaTest extends AbstractAppStubTest {
    private static MockPart part(String name, String fileName, String type) {
        MockPart p = new MockPart(name, fileName, new byte[]{1, 2, 3});
        p.getHeaders().setContentType(org.springframework.http.MediaType.parseMediaType(type));
        return p;
    }

    @Test
    void sendPhotoMultipartWithFormattedCaption() throws Exception {
        mvc.perform(multipart("/bot" + TOKEN + "/sendPhoto").part(part("photo", "a.png", "image/png"))
                        .param("chat_id", "333").param("caption", "<b>hi</b>").param("parse_mode", "HTML")
                        .param("reply_markup", "{\"inline_keyboard\":[[{\"text\":\"A\",\"callback_data\":\"a\"}]]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.message_id").value(50))
                .andExpect(jsonPath("$.result.photo[0].file_id").value(UPLOADED.toString()))
                .andExpect(jsonPath("$.result.photo[0].file_size").value(3))
                .andExpect(jsonPath("$.result.caption").value("hi"))
                .andExpect(jsonPath("$.result.caption_entities[0].type").value("bold"))
                .andExpect(jsonPath("$.result.text").doesNotExist());
        assertEquals("UPLOAD IMAGE a.png image/png 3", CALLS.get(0));
        String post = CALLS.get(1);
        assertTrue(post.contains("\"text\":\"**hi**\""), post);
        assertTrue(post.contains("\"attachmentIds\":[\"" + UPLOADED + "\"]"), post);
        assertTrue(post.contains("\"replyMarkup\""), post);
    }

    @Test
    void sendDocumentByFileIdAndReply() throws Exception {
        UUID replyTo = UUID.randomUUID();
        jdbc.update("INSERT INTO messages (id, chat_id, chat_seq) VALUES (?, ?, 9)", replyTo, CHAT);
        call("sendDocument", "{\"chat_id\":333,\"document\":\"" + KNOWN + "\",\"reply_to_message_id\":9}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.document.file_id").value(KNOWN.toString()))
                .andExpect(jsonPath("$.result.document.file_name").value("known.pdf"))
                .andExpect(jsonPath("$.result.document.mime_type").value("application/pdf"));
        assertTrue(CALLS.get(0).startsWith("GET /internal/bots/" + BOT + "/files/" + KNOWN), CALLS.get(0));
        assertTrue(CALLS.get(1).contains("\"replyToMessageId\":\"" + replyTo + "\""), CALLS.get(1));
        assertTrue(CALLS.get(1).contains("\"attachmentIds\":[\"" + KNOWN + "\"]"), CALLS.get(1));
    }

    @Test
    void sendByUrlPassesUrlAndKindToApp() throws Exception {
        call("sendDocument", "{\"chat_id\":333,\"document\":\"https://example.com/a.pdf\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.document.file_id").value(UPLOADED.toString()));
        assertTrue(CALLS.get(0).contains("/files/url") && CALLS.get(0).contains("\"url\":\"https://example.com/a.pdf\"")
                && CALLS.get(0).contains("\"kind\":\"DOCUMENT\""), CALLS.get(0));
    }

    @Test
    void voiceVideoAudioAndStickerResponses() throws Exception {
        mvc.perform(multipart("/bot" + TOKEN + "/sendVoice").part(part("voice", "v.ogg", "audio/ogg"))
                        .param("chat_id", "333").param("duration", "7"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.voice.duration").value(7))
                .andExpect(jsonPath("$.result.voice.file_id").value(UPLOADED.toString()));
        assertEquals("UPLOAD VOICE v.ogg audio/ogg 3", CALLS.get(0));

        lastKind = "VIDEO";
        limiter.reset();
        mvc.perform(multipart("/bot" + TOKEN + "/sendVideo").part(part("video", "v.mp4", "video/mp4")).param("chat_id", "333"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.video.file_id").value(UPLOADED.toString()));
        limiter.reset();
        mvc.perform(multipart("/bot" + TOKEN + "/sendAudio").part(part("audio", "a.mp3", "audio/mpeg")).param("chat_id", "333"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.audio.file_id").value(UPLOADED.toString()));
        limiter.reset();
        mvc.perform(multipart("/bot" + TOKEN + "/sendSticker").part(part("sticker", "s.webp", "image/webp")).param("chat_id", "333"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.sticker.file_id").value(UPLOADED.toString()))
                .andExpect(jsonPath("$.result.sticker.type").value("regular"));
    }

    @Test
    void attachReferenceIsResolved() throws Exception {
        mvc.perform(multipart("/bot" + TOKEN + "/sendDocument").part(part("file1", "r.txt", "text/plain"))
                        .param("chat_id", "333").param("document", "attach://file1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.document.file_id").value(UPLOADED.toString()));
        assertTrue(CALLS.get(0).startsWith("UPLOAD DOCUMENT r.txt"), CALLS.get(0));
    }

    @Test
    void wrongFileIdAndMissingFile() throws Exception {
        call("sendPhoto", "{\"chat_id\":333,\"photo\":\"nonsense\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file_id"));
        limiter.reset();
        call("sendPhoto", "{\"chat_id\":333,\"photo\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file_id"));
        limiter.reset();
        call("sendPhoto", "{\"chat_id\":333}").andExpect(status().isBadRequest());
        call("getFile", "{\"file_id\":\"" + UUID.randomUUID() + "\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file_id"));
    }

    @Test
    void getFileAndDownload() throws Exception {
        MvcResult r = call("getFile", "{\"file_id\":\"" + KNOWN + "\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.result.file_size").value(5))
                .andExpect(jsonPath("$.result.file_path").value(KNOWN + "/known.pdf")).andReturn();
        assertTrue(r.getResponse().getContentAsString(StandardCharsets.UTF_8).contains(KNOWN.toString().replace("-", "")));
        mvc.perform(get("/file/bot" + TOKEN + "/" + KNOWN + "/known.pdf")).andExpect(status().isOk())
                .andExpect(content().bytes("hello".getBytes(StandardCharsets.UTF_8)));
        // #736: python-telegram-bot 22 кодирует путь (urllib.parse.quote): «:» токена приходит как %3A
        mvc.perform(get(java.net.URI.create("/file/bot" + TOKEN.replace(":", "%3A") + "/" + KNOWN + "/known.pdf")))
                .andExpect(status().isOk()).andExpect(content().bytes("hello".getBytes(StandardCharsets.UTF_8)));
        // чужой файл — 400 wrong file_id
        mvc.perform(get("/file/bot" + TOKEN + "/" + UUID.randomUUID() + "/x.bin")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: wrong file_id"));
        mvc.perform(get("/file/bot" + TOKEN.replace("111", "999") + "/" + KNOWN + "/known.pdf")).andExpect(status().isUnauthorized());
    }
}
