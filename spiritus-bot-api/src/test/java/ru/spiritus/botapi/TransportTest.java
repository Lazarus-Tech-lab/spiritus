package ru.spiritus.botapi;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransportTest extends AbstractBotApiTest {
    @Test
    void getAndPostInAllFormatsReturnOkEnvelope() throws Exception {
        mvc.perform(get("/bot" + TOKEN + "/getMe")).andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true)).andExpect(jsonPath("$.result.id").value(111));
        mvc.perform(post("/bot" + TOKEN + "/getMe").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
        mvc.perform(post("/bot" + TOKEN + "/getMe").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("a", "b"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
        mvc.perform(multipart("/bot" + TOKEN + "/getMe").param("a", "b"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void methodNameIsCaseInsensitive() throws Exception {
        mvc.perform(get("/bot" + TOKEN + "/getme")).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void unknownMethodIs404WithTelegramShape() throws Exception {
        mvc.perform(get("/bot" + TOKEN + "/sendInvoice")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.error_code").value(404))
                .andExpect(jsonPath("$.description").value("Not Found: method not supported by Spiritus"));
    }

    @Test
    void logOutCloseAndHarmlessMethodsAreOk() throws Exception {
        for (String m : new String[]{"logOut", "close", "deleteWebhook", "setChatMenuButton"}) {
            mvc.perform(post("/bot" + TOKEN + "/" + m).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true))
                    .andExpect(jsonPath("$.result").value(true));
        }
    }

    @Test
    void malformedJsonBodyIs400() throws Exception {
        mvc.perform(post("/bot" + TOKEN + "/getUpdates").contentType(MediaType.APPLICATION_JSON).content("{oops"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.error_code").value(400));
    }

    @Test
    void fileEndpointIsRoutedAndRejectsUnknownFileId() throws Exception {
        mvc.perform(get("/file/bot" + TOKEN + "/photos/a.jpg")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false)).andExpect(jsonPath("$.description").value("Bad Request: wrong file_id"));
    }
}
