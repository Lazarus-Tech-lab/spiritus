package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Интеграционный сценарий v3: сессии/выход, SELF, каналы и комментарии, пересылка, поиск, папки, админ-лимит, медиа-виды. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class V3FlowIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private record Auth(String token, String refreshCookie, String userId) {}

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }
    private String bearer(String t) { return "Bearer " + t; }

    private Auth register(String username) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = json(r);
        String cookie = r.getResponse().getHeader("Set-Cookie");
        String refresh = cookie.substring(0, cookie.indexOf(';'));
        return new Auth(body.get("accessToken").asText(), refresh, body.get("id").asText());
    }

    private Auth login(String username, String deviceName, String userAgent) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/auth/login")
                        .header("X-Device-Name", deviceName)
                        .header("User-Agent", userAgent)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = json(r);
        String cookie = r.getResponse().getHeader("Set-Cookie");
        String refresh = cookie.substring(0, cookie.indexOf(';'));
        return new Auth(body.get("accessToken").asText(), refresh, body.get("id").asText());
    }

    private String selfChatId(String token) throws Exception {
        MvcResult r = mockMvc.perform(get("/api/chats").param("limit", "100").header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn();
        for (JsonNode chat : json(r).get("items")) {
            if ("SELF".equals(chat.get("type").asText())) return chat.get("id").asText();
        }
        throw new AssertionError("SELF chat not found");
    }

    private String uploadPng(String path, String token, String data) throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "a.png", "image/png", data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return mockMvc.perform(multipart(path).file(file).header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String avatarSeenBy(String userId, String token) throws Exception {
        JsonNode n = json(mockMvc.perform(get("/api/users/{id}", userId).header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn()).get("avatarUrl");
        return n == null || n.isNull() ? null : n.asText();
    }

    /** #332: кто видит фото профиля — режим, исключения, публичное фото; история скрыта от тех, кому не видно. */
    @Test
    void avatarPrivacyFlow() throws Exception {
        Auth alice = register("pvalice");
        Auth bob = register("pvbob");
        Auth carol = register("pvcarol");
        String main = objectMapper.readTree(uploadPng("/api/users/me/avatar", alice.token(), "MAIN")).get("avatarUrl").asText();
        String pub = objectMapper.readTree(uploadPng("/api/users/me/public-photo", alice.token(), "PUB")).get("publicPhotoUrl").asText();
        assertNotEquals(main, pub);
        // по умолчанию — все видят основное
        assertEquals(main, avatarSeenBy(alice.userId(), bob.token()));

        // «все, кроме Боба»
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"EVERYBODY\",\"denyUserIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.denyUserIds[0]").value(bob.userId()));
        assertEquals(pub, avatarSeenBy(alice.userId(), bob.token()));
        assertEquals(main, avatarSeenBy(alice.userId(), carol.token()));
        assertEquals(main, avatarSeenBy(alice.userId(), alice.token()));
        // история: Бобу — только публичное
        mockMvc.perform(get("/api/users/{id}/photos", alice.userId()).header("Authorization", bearer(bob.token())))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].url").value(pub));
        // старая ссылка без зрителя — публичное (основное открыто не всем)
        mockMvc.perform(get("/api/public/avatars/{id}", alice.userId())).andExpect(content().string("PUB"));

        // «никто, кроме Кэрол»
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"NOBODY\",\"allowUserIds\":[\"" + carol.userId() + "\"],\"denyUserIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visibility").value("NOBODY"))
                .andExpect(jsonPath("$.denyUserIds.length()").value(0));
        assertEquals(pub, avatarSeenBy(alice.userId(), bob.token()));
        assertEquals(main, avatarSeenBy(alice.userId(), carol.token()));

        // без публичного фото — скрытым никакого
        mockMvc.perform(delete("/api/users/me/public-photo").header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicPhotoUrl").doesNotExist());
        assertNull(avatarSeenBy(alice.userId(), bob.token()));
        mockMvc.perform(get("/api/public/avatars/{id}", alice.userId())).andExpect(status().isNotFound());

        // исключение по чату: «никто, кроме участников чата», чужой чат — 404
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"NOBODY\",\"allowChatIds\":[\"" + selfChatId(alice.token()) + "\"]}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"visibility\":\"SOMETIMES\"}"))
                .andExpect(status().isBadRequest());
    }

    /** #333: своё имя и фото для контакта — видно только владельцу, изменения самого пользователя не влияют. */
    @Test
    void contactOverridesFlow() throws Exception {
        Auth alice = register("coalice");
        Auth bob = register("cobob");
        Auth carol = register("cocarol");
        String bobMain = objectMapper.readTree(uploadPng("/api/users/me/avatar", bob.token(), "BOB")).get("avatarUrl").asText();

        mockMvc.perform(put("/api/users/{id}/contact/name", bob.userId()).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"  Бобик  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("Бобик"))
                .andExpect(jsonPath("$.realDisplayName").value("cobob"));
        String own = objectMapper.readTree(uploadPng("/api/users/" + bob.userId() + "/contact/avatar", alice.token(), "MINE")).get("avatarUrl").asText();
        assertTrue(own.startsWith("/api/public/contact-avatars/"));
        mockMvc.perform(get(own)).andExpect(status().isOk()).andExpect(content().string("MINE"));

        // в группе Алиса видит своё имя и фото Боба, Кэрол — настоящие
        String chatId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"g\",\"participantIds\":[\"" + bob.userId() + "\",\"" + carol.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        JsonNode forAlice = participant(chatId, alice.token(), bob.userId());
        assertEquals("Бобик", forAlice.get("displayName").asText());
        assertEquals("cobob", forAlice.get("realDisplayName").asText());
        assertEquals(own, forAlice.get("avatarUrl").asText());
        JsonNode forCarol = participant(chatId, carol.token(), bob.userId());
        assertEquals("cobob", forCarol.get("displayName").asText());
        assertTrue(forCarol.get("realDisplayName") == null || forCarol.get("realDisplayName").isNull());
        assertEquals(bobMain, forCarol.get("avatarUrl").asText());

        // Боб меняет имя и прячет фото — у Алисы остаётся её вариант
        mockMvc.perform(patch("/api/users/me").header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Robert\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.displayName").value("Robert"));
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"visibility\":\"NOBODY\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users/{id}", bob.userId()).header("Authorization", bearer(alice.token())))
                .andExpect(jsonPath("$.displayName").value("Бобик"))
                .andExpect(jsonPath("$.realDisplayName").value("Robert"))
                .andExpect(jsonPath("$.avatarUrl").value(own));
        // сам Боб видит себя как есть
        mockMvc.perform(get("/api/users/{id}", bob.userId()).header("Authorization", bearer(bob.token())))
                .andExpect(jsonPath("$.displayName").value("Robert"));
        mockMvc.perform(get("/api/users/me/contact-overrides").header("Authorization", bearer(alice.token())))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].displayName").value("Бобик"));

        // сброс: пустое имя и удаление фото — запись исчезает
        mockMvc.perform(put("/api/users/{id}/contact/name", bob.userId()).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"\"}"))
                .andExpect(jsonPath("$.displayName").value("Robert"));
        mockMvc.perform(delete("/api/users/{id}/contact/avatar", bob.userId()).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").doesNotExist());
        mockMvc.perform(get(own)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/users/me/contact-overrides").header("Authorization", bearer(alice.token())))
                .andExpect(jsonPath("$.length()").value(0));
        // себя переименовать нельзя
        mockMvc.perform(put("/api/users/{id}/contact/name", alice.userId()).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }

    private JsonNode participant(String chatId, String token, String userId) throws Exception {
        JsonNode chat = json(mockMvc.perform(get("/api/chats/{id}", chatId).header("Authorization", bearer(token)))
                .andExpect(status().isOk()).andReturn());
        for (JsonNode p : chat.get("participants")) if (userId.equals(p.get("userId").asText())) return p;
        throw new AssertionError("participant not found");
    }

    private String sendText(String chatId, String token, String body) throws Exception {
        return json(mockMvc.perform(post("/api/chats/{chatId}/messages", chatId).header("Authorization", bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + body + "\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    /** #274: чужие сообщения удаляют только владелец и администраторы группы/канала; в личных — только свои. */
    @Test
    void moderatorsDeleteOthersMessages() throws Exception {
        Auth owner = register("delowner");
        Auth member = register("delmember");
        String group = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"g\",\"participantIds\":[\"" + member.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String byMember = sendText(group, member.token(), "spam");
        String byOwner = sendText(group, owner.token(), "rules");
        // участник не удаляет чужое
        mockMvc.perform(delete("/api/chats/{c}/messages/{m}", group, byOwner).header("Authorization", bearer(member.token())))
                .andExpect(status().isForbidden());
        // владелец удаляет чужое
        mockMvc.perform(delete("/api/chats/{c}/messages/{m}", group, byMember).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));
        // править чужое нельзя даже владельцу
        mockMvc.perform(patch("/api/chats/{c}/messages/{m}", group, byOwner).header("Authorization", bearer(member.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"x\"}"))
                .andExpect(status().isForbidden());

        // в личном чате чужое не удалить
        String direct = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + member.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String dm = sendText(direct, member.token(), "hi");
        mockMvc.perform(delete("/api/chats/{c}/messages/{m}", direct, dm).header("Authorization", bearer(owner.token())))
                .andExpect(status().isForbidden());
    }

    /** #404: реакции на пост канала анонимны для подписчиков; просмотры — readCount по прочитавшим. */
    @Test
    void channelReactionsAnonymousAndViews() throws Exception {
        Auth owner = register("chrowner");
        Auth sub = register("chrsub");
        String channel = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CHANNEL\",\"title\":\"c\",\"subscriberIds\":[\"" + sub.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String post = sendText(channel, owner.token(), "news");
        mockMvc.perform(put("/api/chats/{c}/messages/{m}/reaction", channel, post).header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"emoji\":\"🔥\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reactions[0].count").value(1))
                // #408: у поста канала поставившие в сводке не раскрываются
                .andExpect(jsonPath("$.reactions[0].userIds").isEmpty());
        // #408: в личном чате — кто поставил (аватарки в капсуле реакции)
        String direct = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + sub.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String dm = sendText(direct, owner.token(), "hi");
        mockMvc.perform(put("/api/chats/{c}/messages/{m}/reaction", direct, dm).header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"emoji\":\"❤️\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/chats/{c}/messages", direct).header("Authorization", bearer(owner.token())))
                .andExpect(jsonPath("$.items[0].reactions[0].userIds[0]").value(sub.userId()));
        // подписчик не видит, кто поставил; владелец видит
        mockMvc.perform(get("/api/chats/{c}/messages/{m}/reactions", channel, post).header("Authorization", bearer(sub.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/chats/{c}/messages/{m}/reactions", channel, post).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(sub.userId()));
        // просмотр: подписчик прочитал — у поста readCount 1
        mockMvc.perform(post("/api/chats/{c}/read", channel).header("Authorization", bearer(sub.token())))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(get("/api/chats/{c}/messages", channel).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].readCount").value(1));
        // #678: повторное прочтение тем же подписчиком и прочтение автором счётчик не меняют
        mockMvc.perform(post("/api/chats/{c}/read", channel).header("Authorization", bearer(sub.token())))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(post("/api/chats/{c}/read", channel).header("Authorization", bearer(owner.token())))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(get("/api/chats/{c}/messages", channel).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].readCount").value(1));
    }

    /** #30: ссылки-приглашения — создание, превью, вступление, лимит (410), повтор, отзыв, права. */
    @Test
    void inviteLinkFlow() throws Exception {
        Auth owner = register("ilowner");
        Auth u1 = register("iluser1");
        Auth u2 = register("iluser2");
        Auth u3 = register("iluser3");
        Auth base = register("ilbase");
        String group = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"GROUP\",\"title\":\"g\",\"participantIds\":[\"" + base.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String channel = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"CHANNEL\",\"title\":\"c\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();

        // не-владелец — 403, личный чат — 400
        mockMvc.perform(post("/api/chats/{c}/invite-links", group).header("Authorization", bearer(u1.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        String self = selfChatId(owner.token());
        mockMvc.perform(post("/api/chats/{c}/invite-links", self).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        JsonNode link = json(mockMvc.perform(post("/api/chats/{c}/invite-links", group).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"usageLimit\":2}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.usageCount").value(0)).andReturn());
        String token = link.get("token").asText();
        String linkId = link.get("id").asText();
        mockMvc.perform(get("/api/chats/{c}/invite-links", group).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/chats/{c}/invite-links", group).header("Authorization", bearer(u1.token())))
                .andExpect(status().isForbidden());

        // превью
        mockMvc.perform(get("/api/invite-links/{t}", token).header("Authorization", bearer(u1.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("g"))
                .andExpect(jsonPath("$.type").value("GROUP")).andExpect(jsonPath("$.participantsCount").value(2))
                .andExpect(jsonPath("$.alreadyMember").value(false));
        mockMvc.perform(get("/api/invite-links/{t}", "nope").header("Authorization", bearer(u1.token())))
                .andExpect(status().isNotFound());

        // вступление; повтор — 200 без роста счётчика
        mockMvc.perform(post("/api/invite-links/{t}/join", token).header("Authorization", bearer(u1.token())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(group));
        mockMvc.perform(post("/api/invite-links/{t}/join", token).header("Authorization", bearer(u1.token())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/chats/{c}/invite-links", group).header("Authorization", bearer(owner.token())))
                .andExpect(jsonPath("$[0].usageCount").value(1));
        assertEquals("MEMBER", participant(group, owner.token(), u1.userId()).get("role").asText());
        mockMvc.perform(get("/api/invite-links/{t}", token).header("Authorization", bearer(u1.token())))
                .andExpect(jsonPath("$.alreadyMember").value(true)).andExpect(jsonPath("$.participantsCount").value(3));

        // второй и лимит
        mockMvc.perform(post("/api/invite-links/{t}/join", token).header("Authorization", bearer(u2.token())))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/invite-links/{t}/join", token).header("Authorization", bearer(u3.token())))
                .andExpect(status().isGone());
        mockMvc.perform(get("/api/invite-links/{t}", token).header("Authorization", bearer(u3.token())))
                .andExpect(status().isGone());

        // канал: SUBSCRIBER; отзыв -> 410
        JsonNode chLink = json(mockMvc.perform(post("/api/chats/{c}/invite-links", channel).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated()).andReturn());
        mockMvc.perform(post("/api/invite-links/{t}/join", chLink.get("token").asText()).header("Authorization", bearer(u1.token())))
                .andExpect(status().isOk());
        assertEquals("SUBSCRIBER", participant(channel, owner.token(), u1.userId()).get("role").asText());
        mockMvc.perform(delete("/api/chats/{c}/invite-links/{id}", channel, chLink.get("id").asText())
                        .header("Authorization", bearer(u1.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/chats/{c}/invite-links/{id}", channel, chLink.get("id").asText())
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/invite-links/{t}/join", chLink.get("token").asText()).header("Authorization", bearer(u2.token())))
                .andExpect(status().isGone());
        assertNotNull(linkId);
    }

    /** #405: фон канала от администратора — виден подписчикам (и картинка), подписчик может отключить, менять — только модераторы. */
    @Test
    void channelWallpaperFlow() throws Exception {
        Auth owner = register("wpowner");
        Auth sub = register("wpsub");
        Auth stranger = register("wpstranger");
        String channel = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CHANNEL\",\"title\":\"c\",\"subscriberIds\":[\"" + sub.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        org.springframework.mock.web.MockMultipartFile img = new org.springframework.mock.web.MockMultipartFile(
                "file", "bg.png", "image/png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3});
        String att = json(mockMvc.perform(multipart("/api/attachments").file(img).header("Authorization", bearer(owner.token())))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        String spec = "{\"type\":\"image\",\"attachmentId\":\"" + att + "\",\"dim\":0.2}";

        // до установки чужая картинка недоступна
        mockMvc.perform(get("/api/attachments/{id}/content", att).header("Authorization", bearer(sub.token())))
                .andExpect(status().isForbidden());
        // подписчик фон канала не меняет
        mockMvc.perform(put("/api/chats/{c}/wallpaper", channel).header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(spec)))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/chats/{c}/wallpaper", channel).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(spec)))
                .andExpect(status().isOk());
        // подписчик видит фон в чате и может скачать картинку, посторонний — нет
        mockMvc.perform(get("/api/chats/{c}", channel).header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wallpaper").value(spec))
                .andExpect(jsonPath("$.wallpaperHidden").value(false));
        mockMvc.perform(get("/api/attachments/{id}/content", att).header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/attachments/{id}/content", att).header("Authorization", bearer(stranger.token())))
                .andExpect(status().isForbidden());
        // подписчик отключил фон у себя
        mockMvc.perform(put("/api/chats/{c}/wallpaper/hidden", channel).header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hidden\":true}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/chats", channel).header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id=='" + channel + "')].wallpaperHidden").value(true));
        mockMvc.perform(get("/api/chats/{c}", channel).header("Authorization", bearer(owner.token())))
                .andExpect(jsonPath("$.wallpaperHidden").value(false));
        // невалидный фон и личный чат — 400
        mockMvc.perform(put("/api/chats/{c}/wallpaper", channel).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody("{\"type\":\"video\"}")))
                .andExpect(status().isBadRequest());
        // владелец убрал фон
        mockMvc.perform(delete("/api/chats/{c}/wallpaper", channel).header("Authorization", bearer(owner.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/chats/{c}", channel).header("Authorization", bearer(sub.token())))
                .andExpect(jsonPath("$.wallpaper").doesNotExist());
    }

    /** #318: тело PUT /backgrounds — {"spec": "<json фона>"}. */
    private String bgBody(String spec) throws Exception { return objectMapper.writeValueAsString(java.util.Map.of("spec", spec)); }

    /** #318: фоны чатов — общий и для чата, только свои чаты, валидация, сброс. */
    @Test
    void chatBackgroundsFlow() throws Exception {
        Auth alice = register("bgalice");
        Auth bob = register("bgbob");
        String aliceSelf = selfChatId(alice.token());
        String gradient = "{\"type\":\"gradient\",\"color\":\"#FF3366FF\",\"color2\":\"#FF7A3DFF\",\"angle\":45,\"dim\":0.2}";
        String color = "{\"type\":\"color\",\"color\":\"#FF112233\"}";
        mockMvc.perform(put("/api/users/me/backgrounds/default").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(gradient)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chatId").doesNotExist());
        mockMvc.perform(put("/api/users/me/backgrounds/{id}", aliceSelf).header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(color)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chatId").value(aliceSelf));
        // повтор — обновление, не дубль
        mockMvc.perform(put("/api/users/me/backgrounds/default").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(gradient)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users/me/backgrounds").header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        // чужой чат — 404, неизвестный тип — 400
        mockMvc.perform(put("/api/users/me/backgrounds/{id}", aliceSelf).header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody(gradient)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/users/me/backgrounds/default").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(bgBody("{\"type\":\"video\"}")))
                .andExpect(status().isBadRequest());
        // фоны личные: у Боба их нет
        mockMvc.perform(get("/api/users/me/backgrounds").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        // сброс фона чата — остаётся общий
        mockMvc.perform(delete("/api/users/me/backgrounds/{id}", aliceSelf).header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/users/me/backgrounds").header("Authorization", bearer(alice.token())))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void sessionsAndSelfFlow() throws Exception {
        Auth alice = register("v3alice");
        // SELF-диалог создан при регистрации, через POST создать нельзя, участников менять нельзя
        String selfId = selfChatId(alice.token());
        mockMvc.perform(post("/api/chats").header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"SELF\"}"))
                .andExpect(status().isBadRequest());
        Auth bob = register("v3bob");
        mockMvc.perform(post("/api/chats/{chatId}/participants", selfId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + bob.userId() + "\"}"))
                .andExpect(status().isBadRequest());

        // вторая сессия (другое устройство) через заголовки запроса
        Auth second = login("v3alice", "phone-pixel", "AndroidUA/1.0");
        MvcResult sessions = mockMvc.perform(get("/api/auth/sessions").header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk()).andReturn();
        JsonNode list = json(sessions);
        assertTrue(list.size() >= 2);
        int currentCount = 0;
        String otherSessionId = null;
        for (JsonNode s : list) {
            assertNotNull(s.get("deviceName"));
            assertFalse(s.has("refreshTokenHash"), "refresh hash must not leak");
            if (s.get("current").asBoolean()) currentCount++;
            if (!s.get("current").asBoolean()) otherSessionId = s.get("id").asText();
        }
        assertEquals(1, currentCount);
        assertNotNull(otherSessionId);

        // отзыв второй сессии: перестают работать и refresh, и access (#252 — сразу, не через 25 мин)
        mockMvc.perform(get("/api/users/me").header("Authorization", bearer(second.token())))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/auth/sessions/{id}", otherSessionId).header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/refresh").header("Cookie", second.refreshCookie()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/me").header("Authorization", bearer(second.token())))
                .andExpect(status().isUnauthorized());

        // чужая сессия по id — 404
        String bobSessionId = json(mockMvc.perform(get("/api/auth/sessions").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk()).andReturn()).get(0).get("id").asText();
        mockMvc.perform(delete("/api/auth/sessions/{id}", bobSessionId).header("Authorization", bearer(alice.token())))
                .andExpect(status().isNotFound());

        // logout: сессия отозвана, cookie очищена; access этой сессии больше не принимается (#252)
        mockMvc.perform(post("/api/auth/logout").header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/users/me").header("Authorization", bearer(alice.token())))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").header("Cookie", alice.refreshCookie()))
                .andExpect(status().isUnauthorized());

        // logout-all: свежий логин, отзыв всех сессий
        Auth third = login("v3alice", "laptop", "UA3");
        mockMvc.perform(post("/api/auth/logout-all").header("Authorization", bearer(third.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/refresh").header("Cookie", third.refreshCookie()))
                .andExpect(status().isUnauthorized());
    }

    /** #53: приглашение вместо мгновенного добавления: сообщение со ссылкой в личке, вступление с ролью, refresh, 409, POSTER → 400, удаление чата. */
    @Test
    void chatInviteFlow() throws Exception {
        Auth owner = register("v3invowner");
        Auth guest = register("v3invguest");
        MvcResult created = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CHANNEL\",\"title\":\"inv-news\"}"))
                .andExpect(status().isCreated()).andReturn();
        String chatId = json(created).get("id").asText();

        // POSTER больше не допускается
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + guest.userId() + "\",\"role\":\"POSTER\"}"))
                .andExpect(status().isBadRequest());

        // приглашение: участников всё ещё один
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + guest.userId() + "\",\"role\":\"SUBSCRIBER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participants.length()").value(1));
        // повторное приглашение с другой ролью обновляет строку (не падает на UNIQUE)
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + guest.userId() + "\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk());

        // #572: принятие карточки — роль ADMIN из (обновлённого) приглашения
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // уже участник — 409
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + guest.userId() + "\"}"))
                .andExpect(status().isConflict());

        // смена роли на POSTER — 400
        mockMvc.perform(patch("/api/chats/{c}/participants/{u}", chatId, guest.userId())
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"POSTER\"}"))
                .andExpect(status().isBadRequest());

        // #53/#572: вступление по общей ссылке при PENDING-приглашении берёт роль из приглашения
        Auth linked = register("v3invlinked");
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + linked.userId() + "\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isOk());
        String linkToken = json(mockMvc.perform(post("/api/chats/{c}/invite-links", chatId)
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated()).andReturn()).get("token").asText();
        mockMvc.perform(post("/api/invite-links/{t}/join", linkToken).header("Authorization", bearer(linked.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));

        // удаление чата с PENDING-приглашением проходит
        Auth other = register("v3invother");
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + other.userId() + "\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/chats/{c}", chatId).header("Authorization", bearer(owner.token())))
                .andExpect(status().isNoContent());
    }

    /** #572: адресная карточка-приглашение: invite в MessageResponse, чужой — 404, decline → 410, повторное приглашение, просрочка, без ссылок. */
    @Test
    void chatInviteCardFlow() throws Exception {
        Auth owner = register("v3cardowner");
        Auth guest = register("v3cardguest");
        Auth stranger = register("v3cardstranger");
        String chatId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CHANNEL\",\"title\":\"card-news\"}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        invite(owner, chatId, guest, "SUBSCRIBER");

        String dmId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(guest.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + owner.userId() + "\"]}"))
                .andReturn()).get("id").asText();
        JsonNode card = lastMessage(guest, dmId);
        assertEquals("card-news", card.get("body").asText());
        assertFalse(card.get("body").asText().contains("spiritus://join/"));
        JsonNode inv = card.get("invite");
        assertEquals(chatId, inv.get("chatId").asText());
        assertEquals("CHANNEL", inv.get("chatType").asText());
        assertEquals("card-news", inv.get("title").asText());
        assertEquals("SUBSCRIBER", inv.get("role").asText());
        assertEquals("PENDING", inv.get("status").asText());
        assertEquals(guest.userId(), inv.get("inviteeId").asText());
        assertFalse(inv.get("expiresAt").isNull());
        // отправитель видит ту же карточку
        assertEquals("PENDING", lastMessage(owner, dmId).get("invite").get("status").asText());

        // общих ссылок не создано
        mockMvc.perform(get("/api/chats/{c}/invite-links", chatId).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // чужой не может ни принять, ни отклонить
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(stranger.token())))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/chats/{c}/invite/decline", chatId).header("Authorization", bearer(stranger.token())))
                .andExpect(status().isNotFound());

        // отклонение → карточка DECLINED, принять уже нельзя
        mockMvc.perform(post("/api/chats/{c}/invite/decline", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isNoContent());
        assertEquals("DECLINED", lastMessage(guest, dmId).get("invite").get("status").asText());
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isGone());

        // повторное приглашение: новая карточка PENDING, у старой invite=null
        String oldCardId = card.get("id").asText();
        invite(owner, chatId, guest, "ADMIN");
        JsonNode fresh = lastMessage(guest, dmId);
        assertNotEquals(oldCardId, fresh.get("id").asText());
        assertEquals("PENDING", fresh.get("invite").get("status").asText());
        JsonNode old = json(mockMvc.perform(get("/api/chats/{c}/messages/{m}", dmId, oldCardId)
                        .header("Authorization", bearer(guest.token())))
                .andExpect(status().isOk()).andReturn());
        assertTrue(old.get("invite") == null || old.get("invite").isNull(), old.toString());

        // просрочка → EXPIRED, accept 410
        jdbc.update("UPDATE chat_invites SET expires_at = ? WHERE chat_id = ?",
                java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(60)), java.util.UUID.fromString(chatId));
        assertEquals("EXPIRED", lastMessage(guest, dmId).get("invite").get("status").asText());
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isGone());

        // новое приглашение → принятие, роль ADMIN, повторный accept идемпотентен, decline — 409
        invite(owner, chatId, guest, "ADMIN");
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"));
        assertEquals("ACCEPTED", lastMessage(owner, dmId).get("invite").get("status").asText());
        mockMvc.perform(post("/api/chats/{c}/invite/accept", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/chats/{c}/invite/decline", chatId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/chats/{c}/invite-links", chatId).header("Authorization", bearer(owner.token())))
                .andExpect(jsonPath("$.length()").value(0));

        // группа: вступление с ролью MEMBER
        String groupId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"GROUP\",\"title\":\"card-group\",\"participantIds\":[\"" + stranger.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        invite(owner, groupId, guest, null);
        assertEquals("GROUP", lastMessage(guest, dmId).get("invite").get("chatType").asText());
        mockMvc.perform(post("/api/chats/{c}/invite/accept", groupId).header("Authorization", bearer(guest.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("MEMBER"));
    }

    private JsonNode sendContact(Auth from, String chatId, String contactUserId, int expectedStatus) throws Exception {
        MvcResult r = mockMvc.perform(post("/api/chats/{c}/messages", chatId).header("Authorization", bearer(from.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"мусор\",\"contactUserId\":\"" + contactUserId + "\"}"))
                .andExpect(status().is(expectedStatus)).andReturn();
        return json(r);
    }

    /** #586: сообщение-контакт: body «@ник», имя/аватар для каждого получателя свои (override, приватность), пересылка, отказы. */
    @Test
    void contactCardFlow() throws Exception {
        Auth a = register("ccarda");
        Auth b = register("ccardb");
        Auth c = register("ccardc");
        String main = objectMapper.readTree(uploadPng("/api/users/me/avatar", c.token(), "CMAIN")).get("avatarUrl").asText();
        String dmId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andReturn()).get("id").asText();

        JsonNode sent = sendContact(a, dmId, c.userId(), 201);
        assertEquals("@ccardc", sent.get("body").asText());
        JsonNode card = sent.get("contact");
        assertEquals(c.userId(), card.get("userId").asText());
        assertEquals("ccardc", card.get("username").asText());
        assertEquals("ccardc", card.get("displayName").asText());
        assertEquals(main, card.get("avatarUrl").asText());
        assertFalse(card.get("inContacts").asBoolean());
        assertFalse(card.get("updatedAt").isNull());
        JsonNode seenByB = lastMessage(b, dmId);
        assertEquals("@ccardc", seenByB.get("body").asText());
        assertEquals("ccardc", seenByB.get("contact").get("displayName").asText());

        // у B свой override имени на C; A видит настоящее
        mockMvc.perform(put("/api/users/{id}/contact/name", c.userId()).header("Authorization", bearer(b.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Сиси\"}"))
                .andExpect(status().isOk());
        assertEquals("Сиси", lastMessage(b, dmId).get("contact").get("displayName").asText());
        assertEquals("ccardc", lastMessage(a, dmId).get("contact").get("displayName").asText());

        // C прячет фото от всех, кроме A: B видит avatarUrl = null, A — фото
        mockMvc.perform(put("/api/users/me/privacy/avatar").header("Authorization", bearer(c.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibility\":\"NOBODY\",\"allowUserIds\":[\"" + a.userId() + "\"]}"))
                .andExpect(status().isOk());
        JsonNode hidden = lastMessage(b, dmId).get("contact");
        assertTrue(hidden.get("avatarUrl") == null || hidden.get("avatarUrl").isNull(), hidden.toString());
        assertEquals(main, lastMessage(a, dmId).get("contact").get("avatarUrl").asText());

        // inContacts после добавления в контакты B
        mockMvc.perform(put("/api/users/{id}/contact", c.userId()).header("Authorization", bearer(b.token())))
                .andExpect(status().is2xxSuccessful());
        assertTrue(lastMessage(b, dmId).get("contact").get("inContacts").asBoolean());

        // пересылка копирует контакт
        JsonNode copy = json(mockMvc.perform(post("/api/chats/{c}/messages/forward", dmId)
                        .header("Authorization", bearer(a.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceMessageId\":\"" + sent.get("id").asText() + "\"}"))
                .andExpect(status().isCreated()).andReturn());
        assertEquals(c.userId(), copy.get("contact").get("userId").asText());
        assertEquals("@ccardc", copy.get("body").asText());

        // правка контакта — 400; несуществующий пользователь — 404
        mockMvc.perform(patch("/api/chats/{c}/messages/{m}", dmId, sent.get("id").asText())
                        .header("Authorization", bearer(a.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"x\"}"))
                .andExpect(status().isBadRequest());
        sendContact(a, dmId, java.util.UUID.randomUUID().toString(), 404);

        // SECRET — 403
        String secretId = json(mockMvc.perform(post("/api/chats").header("Authorization", bearer(a.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + b.userId() + "\"]}"))
                .andReturn()).get("id").asText();
        sendContact(a, secretId, c.userId(), 403);
    }

    private void invite(Auth owner, String chatId, Auth user, String role) throws Exception {
        String body = role == null ? "{\"userId\":\"" + user.userId() + "\"}"
                : "{\"userId\":\"" + user.userId() + "\",\"role\":\"" + role + "\"}";
        mockMvc.perform(post("/api/chats/{c}/participants", chatId).header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    /** Самое новое сообщение лички (лента — от новых к старым). */
    private JsonNode lastMessage(Auth viewer, String dmId) throws Exception {
        JsonNode items = json(mockMvc.perform(get("/api/chats/{c}/messages", dmId)
                        .header("Authorization", bearer(viewer.token())))
                .andExpect(status().isOk()).andReturn()).get("items");
        JsonNode newest = items.get(0);
        for (JsonNode m : items) {
            if (java.time.Instant.parse(m.get("createdAt").asText())
                    .isAfter(java.time.Instant.parse(newest.get("createdAt").asText()))) newest = m;
        }
        return newest;
    }

    @Test
    void channelFlow() throws Exception {
        Auth owner = register("v3owner");
        Auth poster = register("v3poster");
        Auth sub = register("v3sub");

        MvcResult created = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"CHANNEL\",\"title\":\"news\",\"posterIds\":[\"" + poster.userId() + "\"],\"subscriberIds\":[\"" + sub.userId() + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CHANNEL"))
                .andExpect(jsonPath("$.allowComments").value(true))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andReturn();
        String chatId = json(created).get("id").asText();

        // подписчик писать не может, poster может
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"spam\"}"))
                .andExpect(status().isForbidden());
        MvcResult post = mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(poster.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"post one\"}"))
                .andExpect(status().isCreated()).andReturn();
        String postId = json(post).get("id").asText();

        // комментарий подписчика при разрешённых комментариях
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"nice post\",\"parentMessageId\":\"" + postId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parentMessageId").value(postId));

        // владелец запрещает комментарии -> 403; разрешает обратно
        mockMvc.perform(patch("/api/chats/{chatId}/settings", chatId)
                        .header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowComments\":false}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/chats/{chatId}/settings", chatId)
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowComments\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowComments").value(false));
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"another\",\"parentMessageId\":\"" + postId + "\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/chats/{chatId}/settings", chatId)
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowComments\":true}"))
                .andExpect(status().isOk());

        // список комментариев
        mockMvc.perform(get("/api/chats/{chatId}/messages/{postId}/comments", chatId, postId)
                        .header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("nice post"))
                .andExpect(jsonPath("$.items[0].commentCount").value(0));

        // commentCount на посте в истории
        MvcResult history = mockMvc.perform(get("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk()).andReturn();
        boolean foundWithCount = false;
        for (JsonNode m : json(history).get("items")) {
            if (postId.equals(m.get("id").asText())) foundWithCount = m.get("commentCount").asLong() == 1;
        }
        assertTrue(foundWithCount, "channel post must carry commentCount=1");

        // #253: общая лента комментариев канала — только OWNER/ADMIN; непрочитанные и отметка прочтения
        mockMvc.perform(get("/api/chats/{chatId}/comments", chatId).header("Authorization", bearer(sub.token())))
                .andExpect(status().isForbidden());
        // #53: posterIds теперь ADMIN, поэтому «бывший poster» читает общую ленту комментариев
        mockMvc.perform(get("/api/chats/{chatId}/comments", chatId).header("Authorization", bearer(poster.token())))
                .andExpect(status().isOk());
        MvcResult second = mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(poster.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"post two\"}"))
                .andExpect(status().isCreated()).andReturn();
        String secondId = json(second).get("id").asText();
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(sub.token())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"second comment\",\"parentMessageId\":\"" + secondId + "\"}"))
                .andExpect(status().isCreated());
        MvcResult firstPage = mockMvc.perform(get("/api/chats/{chatId}/comments", chatId).param("limit", "1")
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].body").value("second comment"))
                .andExpect(jsonPath("$.posts[0].id").value(secondId))
                .andExpect(jsonPath("$.unreadCount").value(2)).andReturn();
        mockMvc.perform(get("/api/chats/{chatId}/comments", chatId).param("limit", "1")
                        .param("cursor", json(firstPage).get("nextCursor").asText())
                        .header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].body").value("nice post"))
                .andExpect(jsonPath("$.posts[0].id").value(postId))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        mockMvc.perform(get("/api/chats/comment-threads").header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].chatId").value(chatId))
                .andExpect(jsonPath("$[0].lastComment.body").value("second comment"))
                .andExpect(jsonPath("$[0].unreadCount").value(2));
        mockMvc.perform(get("/api/chats/comment-threads").header("Authorization", bearer(sub.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/chats/{chatId}/comments/read", chatId).header("Authorization", bearer(sub.token())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/chats/{chatId}/comments/read", chatId).header("Authorization", bearer(owner.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/chats/{chatId}/comments", chatId).header("Authorization", bearer(owner.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.unreadCount").value(0));

        // смена роли: только владелец; понижение poster до subscriber отбирает право писать
        mockMvc.perform(patch("/api/chats/{chatId}/participants/{userId}", chatId, poster.userId())
                        .header("Authorization", bearer(sub.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUBSCRIBER\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/chats/{chatId}/participants/{userId}", chatId, poster.userId())
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUBSCRIBER\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(poster.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"demoted\"}"))
                .andExpect(status().isForbidden());

        // последнего OWNER понизить нельзя
        mockMvc.perform(patch("/api/chats/{chatId}/participants/{userId}", chatId, owner.userId())
                        .header("Authorization", bearer(owner.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"SUBSCRIBER\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void forwardSearchAndFilterFlow() throws Exception {
        Auth alice = register("v3falice");
        Auth bob = register("v3fbob");
        MvcResult chat = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        String chatId = json(chat).get("id").asText();

        // пустое тело без вложений — 400
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"   \"}"))
                .andExpect(status().isBadRequest());

        // вложение + пустое тело — ок
        MockMultipartFile img = new MockMultipartFile("file", "pic.png", "image/png",
                "PNG".getBytes(StandardCharsets.UTF_8));
        MvcResult upload = mockMvc.perform(multipart("/api/attachments").file(img)
                        .header("Authorization", bearer(alice.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("IMAGE"))
                .andReturn();
        String attachmentId = json(upload).get("id").asText();
        MvcResult mediaMsg = mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"\",\"attachmentIds\":[\"" + attachmentId + "\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.body").value(org.hamcrest.Matchers.nullValue()))
                .andReturn();
        String mediaMessageId = json(mediaMsg).get("id").asText();

        // текстовая с ссылкой
        mockMvc.perform(post("/api/chats/{chatId}/messages", chatId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Findable Text https://example.com/page\"}"))
                .andExpect(status().isCreated());

        // пересылка в SELF
        String selfId = selfChatId(alice.token());
        mockMvc.perform(post("/api/chats/{targetChatId}/messages/forward", selfId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceMessageId\":\"" + mediaMessageId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.forwardedFromMessageId").value(mediaMessageId))
                .andExpect(jsonPath("$.forwardedFromNickname").value("v3falice"))
                .andExpect(jsonPath("$.attachments[0].kind").value("IMAGE"))
                .andExpect(jsonPath("$.attachments[0].fileName").value("pic.png"));

        // поиск по тексту без учёта регистра
        mockMvc.perform(get("/api/chats/{chatId}/messages/search", chatId)
                        .param("query", "FINDABLE").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        // фильтры истории
        mockMvc.perform(get("/api/chats/{chatId}/messages", chatId)
                        .param("type", "LINKS").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mockMvc.perform(get("/api/chats/{chatId}/messages", chatId)
                        .param("type", "MEDIA").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mockMvc.perform(get("/api/chats/{chatId}/messages", chatId)
                        .param("type", "DOCUMENTS").header("Authorization", bearer(bob.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mockMvc.perform(get("/api/chats/{chatId}/messages", chatId)
                        .param("type", "WRONG").header("Authorization", bearer(bob.token())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void chatFoldersFlow() throws Exception {
        Auth alice = register("v3galice");
        mockMvc.perform(get("/api/users/me/chat-folders").header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        String firstFolderId = null;
        for (int i = 1; i <= 10; i++) {
            MvcResult r = mockMvc.perform(post("/api/users/me/chat-folders")
                            .header("Authorization", bearer(alice.token()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"Folder" + i + "\",\"color\":\"blue\",\"sortOrder\":" + i + "}"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.chatCount").value(0))
                    .andReturn();
            if (i == 1) firstFolderId = json(r).get("id").asText();
        }
        // 11-я папка — 400
        mockMvc.perform(post("/api/users/me/chat-folders")
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Eleven\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(patch("/api/users/me/chat-folders/{folderId}", firstFolderId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Renamed"));

        // назначение папки чату
        Auth bob = register("v3gbob");
        MvcResult chat = mockMvc.perform(post("/api/chats")
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn();
        String chatId = json(chat).get("id").asText();
        mockMvc.perform(patch("/api/chats/{chatId}/folder", chatId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"folderId\":\"" + firstFolderId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chatFolderId").value(firstFolderId));

        // чужая папка — 404
        MvcResult bobFolder = mockMvc.perform(post("/api/users/me/chat-folders")
                        .header("Authorization", bearer(bob.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"BobFolder\"}"))
                .andExpect(status().isCreated()).andReturn();
        String bobFolderId = json(bobFolder).get("id").asText();
        mockMvc.perform(patch("/api/chats/{chatId}/folder", chatId)
                        .header("Authorization", bearer(alice.token()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"folderId\":\"" + bobFolderId + "\"}"))
                .andExpect(status().isNotFound());

        // удаление папки снимает назначение, чат остаётся
        mockMvc.perform(delete("/api/users/me/chat-folders/{folderId}", firstFolderId)
                        .header("Authorization", bearer(alice.token())))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/chats/{chatId}", chatId).header("Authorization", bearer(alice.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.chatFolderId").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void adminSettingsAndMediaKindFlow() throws Exception {
        Auth plain = register("v3plain");
        mockMvc.perform(get("/api/admin/settings").header("Authorization", bearer(plain.token())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("err_forbidden"));

        Auth admin = register("testadmin");
        mockMvc.perform(get("/api/admin/settings").header("Authorization", bearer(admin.token())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUploadSizeMb").value(4096))
                .andExpect(jsonPath("$.key").value("platform"));

        // лимит 1 МБ: загрузка 2 МБ — 413; потом возвращаем 4096
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", bearer(admin.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"maxUploadSizeMb\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxUploadSizeMb").value(1));
        byte[] twoMb = new byte[2 * 1024 * 1024];
        MockMultipartFile big = new MockMultipartFile("file", "big.png", "image/png", twoMb);
        mockMvc.perform(multipart("/api/attachments").file(big)
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("err_payload_too_large"));
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", bearer(admin.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"maxUploadSizeMb\":4096}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/admin/settings")
                        .header("Authorization", bearer(admin.token()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"maxUploadSizeMb\":4097}"))
                .andExpect(status().isBadRequest());

        // голосовое: kind=VOICE требует durationSec, потолка нет — запись без лимита по времени
        MockMultipartFile voice = new MockMultipartFile("file", "voice.ogg", "audio/ogg",
                "voice-bytes".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/attachments").file(voice)
                        .param("kind", "VOICE")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/attachments").file(voice)
                        .param("kind", "VOICE").param("durationSec", "181")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("VOICE"))
                .andExpect(jsonPath("$.durationSec").value(181));
        mockMvc.perform(multipart("/api/attachments").file(voice)
                        .param("kind", "VOICE").param("durationSec", "60")
                        .param("waveform", "AAo/f//A")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.kind").value("VOICE"))
                .andExpect(jsonPath("$.durationSec").value(60))
                .andExpect(jsonPath("$.waveform").value("AAo/f//A"));
        // волна: не base64, слишком длинная, не у голосового — 400
        mockMvc.perform(multipart("/api/attachments").file(voice)
                        .param("kind", "VOICE").param("durationSec", "5").param("waveform", "%%%")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/attachments").file(voice)
                        .param("kind", "VOICE").param("durationSec", "5")
                        .param("waveform", java.util.Base64.getEncoder().encodeToString(new byte[101]))
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isBadRequest());

        MockMultipartFile videoMsg = new MockMultipartFile("file", "vm.mp4", "video/mp4",
                "vm-bytes".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/api/attachments").file(videoMsg)
                        .param("kind", "VIDEO_MESSAGE").param("durationSec", "180")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.waveform").doesNotExist())
                .andExpect(jsonPath("$.kind").value("VIDEO_MESSAGE"))
                .andExpect(jsonPath("$.durationSec").value(180));
        // кружок ограничен 180 с (лимит снят только с голосового)
        mockMvc.perform(multipart("/api/attachments").file(videoMsg)
                        .param("kind", "VIDEO_MESSAGE").param("durationSec", "181")
                        .header("Authorization", bearer(admin.token())))
                .andExpect(status().isBadRequest());
    }
}
