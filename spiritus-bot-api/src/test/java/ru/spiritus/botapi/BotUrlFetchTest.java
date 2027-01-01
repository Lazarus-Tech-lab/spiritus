package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #735: загрузка по URL выполняется в spiritus-app (SSRF-защита, лимиты, редиректы — SafeHttpFetcherTest и InternalBotMediaTest);
 * здесь — что bot-api передаёт URL и переводит отказ app в Bot API 400.
 */
class BotUrlFetchTest extends AbstractAppStubTest {
    @Test
    void internalAddressIsRejectedWithWrongHttpUrl() throws Exception {
        urlError = "wrong HTTP URL";
        call("sendPhoto", "{\"chat_id\":333,\"photo\":\"http://127.0.0.1/a.png\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.description").value("Bad Request: wrong HTTP URL"));
        assertTrue(CALLS.get(0).contains("\"kind\":\"IMAGE\""), CALLS.get(0));
        // сообщение не отправлено
        assertTrue(CALLS.stream().noneMatch(c -> c.startsWith("POST /internal/bots/" + BOT + "/messages")), CALLS.toString());
    }

    @Test
    void oversizeAndFetchFailuresAreBadRequests() throws Exception {
        urlError = "file is too big";
        call("sendDocument", "{\"chat_id\":333,\"document\":\"https://example.com/big.bin\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: file is too big"));
        urlError = "failed to get HTTP URL content";
        limiter.reset();
        call("sendVideo", "{\"chat_id\":333,\"video\":\"https://example.com/v.mp4\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.description").value("Bad Request: failed to get HTTP URL content"));
    }

    @Test
    void urlSchemeIsCaseInsensitive() throws Exception {
        call("sendPhoto", "{\"chat_id\":333,\"photo\":\"HTTPS://example.com/a.png\"}").andExpect(status().isOk());
        assertTrue(CALLS.get(0).contains("/files/url"), CALLS.get(0));
    }
}
