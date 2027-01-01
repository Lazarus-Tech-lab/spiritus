package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.BotUpdatePublisher;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #695: bot.update.message — публикуется для сообщения человека в DIRECT с ботом, после коммита, без влияния на отправку. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MessageBotEventTest {

    @TestConfiguration
    static class Cfg {
        @Bean @Primary
        RecordingPublisher recordingMessagePublisher() { return new RecordingPublisher(); }
    }

    static class RecordingPublisher implements BotUpdatePublisher {
        final List<MessageUpdate> messages = new CopyOnWriteArrayList<>();
        volatile boolean fail;
        @Override public void publishCallbackQuery(CallbackQuery update) { }
        @Override public void publishMessage(MessageUpdate update) {
            if (fail) throw new IllegalStateException("rabbit down");
            messages.add(update);
        }
        @Override public void publishInlineQuery(InlineQuery update) { }
        @Override public void publishChosenInlineResult(ChosenInlineResult update) { }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired MessageService messageService;
    @Autowired RecordingPublisher publisher;
    @Autowired ru.spiritus.application.port.out.ChatRepository chatRepository;
    @Autowired ru.spiritus.application.service.AttachmentService attachmentService;

    @BeforeEach
    void reset() { publisher.messages.clear(); publisher.fail = false; }

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private record Auth(String bearer, String userId) {}

    private Auth register() throws Exception {
        String name = "mb" + sfx();
        JsonNode b = json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + name + "\",\"displayName\":\"" + name + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
        return new Auth("Bearer " + b.get("accessToken").asText(), b.get("id").asText());
    }

    private User newBot() {
        User u = users.save(User.createOfKind(UserKind.BOT, "mb" + sfx() + "bot", "Msg Bot", "hash"));
        bots.save(Bot.create(u, null, null, "bot"));
        return u;
    }

    private String direct(Auth who, String otherId) throws Exception {
        return json(mockMvc.perform(post("/api/chats").header("Authorization", who.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + otherId + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
    }

    private JsonNode send(Auth who, String chatId, String body) throws Exception {
        return json(mockMvc.perform(post("/api/chats/" + chatId + "/messages").header("Authorization", who.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"" + body + "\"}"))
                .andExpect(status().isCreated()).andReturn());
    }

    @Test
    void directWithBotPublishesMessageUpdate() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chatId = direct(alice, bot.getId().toString());

        JsonNode sent = send(alice, chatId, "/start");

        assertEquals(1, publisher.messages.size());
        BotUpdatePublisher.MessageUpdate u = publisher.messages.get(0);
        assertEquals(sent.get("id").asText(), u.messageId().toString());
        assertEquals(chatId, u.chatId().toString());
        assertEquals(bot.getId(), u.botUserId());
        assertEquals(alice.userId(), u.fromUserId().toString());
        assertEquals("/start", u.text());
        assertTrue(u.chatSeq() > 0);
        assertNull(u.replyToSeq());
        assertNotNull(u.createdAt());

        send(alice, chatId, "second");
        assertEquals(2, publisher.messages.size());
        assertEquals(u.chatSeq() + 1, publisher.messages.get(1).chatSeq());
    }

    @Test
    void messageFromBotAndPlainChatsDoNotPublish() throws Exception {
        Auth alice = register();
        Auth bob = register();
        User bot = newBot();
        String botChat = direct(alice, bot.getId().toString());

        messageService.sendMessage(bot.getId(), UUID.fromString(botChat), "hi from bot", null, null, null, null);
        assertTrue(publisher.messages.isEmpty(), "сообщение бота не уходит боту");

        String plain = direct(alice, bob.userId());
        send(alice, plain, "hello bob");
        assertTrue(publisher.messages.isEmpty(), "обычный DIRECT не публикует");
    }

    @Test
    void secretChatDoesNotPublishBotUpdate() throws Exception {
        // #696: bot.update.* из SECRET не публикуются (человек ↔ человек; бот в SECRET не попадает)
        Auth alice = register();
        Auth bob = register();
        String secret = json(mockMvc.perform(post("/api/chats").header("Authorization", alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"SECRET\",\"participantIds\":[\"" + bob.userId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(post("/api/chats/" + secret + "/messages").header("Authorization", alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"c2VjcmV0\",\"nonce\":\"bm9uY2U=\"}"))
                .andExpect(status().isCreated());
        assertTrue(publisher.messages.isEmpty());
    }

    @Test
    void secretChatWithBotDoesNotPublish() throws Exception {
        // #735: SECRET, где бот — участник (создан через репозиторий, API такого не допускает):
        // без проверки isDirect сообщение человека ушло бы боту открытым шифротекстом
        Auth alice = register();
        User bot = newBot();
        var secret = chatRepository.saveChat(ru.spiritus.domain.Chat.createSecret(UUID.fromString(alice.userId())));
        chatRepository.saveParticipant(ru.spiritus.domain.ChatParticipant.create(secret.getId(),
                UUID.fromString(alice.userId()), ru.spiritus.domain.ParticipantRole.OWNER));
        chatRepository.saveParticipant(ru.spiritus.domain.ChatParticipant.create(secret.getId(),
                bot.getId(), ru.spiritus.domain.ParticipantRole.MEMBER));
        mockMvc.perform(post("/api/chats/" + secret.getId() + "/messages").header("Authorization", alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"c2VjcmV0\",\"nonce\":\"bm9uY2U=\"}"))
                .andExpect(status().isCreated());
        assertTrue(publisher.messages.isEmpty());
    }

    @Test
    void messageWithAttachmentCarriesFileInfo() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chatId = direct(alice, bot.getId().toString());
        var file = attachmentService.upload(UUID.fromString(alice.userId()), "a.png", "image/png", 3, null, null, null,
                new java.io.ByteArrayInputStream(new byte[]{1, 2, 3}));
        messageService.sendMessage(UUID.fromString(alice.userId()), UUID.fromString(chatId), "cap",
                java.util.List.of(file.getId()), null, null, null);
        assertEquals(1, publisher.messages.size());
        var files = publisher.messages.get(0).attachments();
        assertEquals(1, files.size());
        assertEquals(file.getId(), files.get(0).fileId());
        assertEquals("IMAGE", files.get(0).kind());
        assertEquals(3, files.get(0).sizeBytes());
    }

    @Test
    void publisherFailureDoesNotBreakSending() throws Exception {
        Auth alice = register();
        User bot = newBot();
        String chatId = direct(alice, bot.getId().toString());
        publisher.fail = true;

        JsonNode sent = send(alice, chatId, "still delivered");

        assertEquals("still delivered", sent.get("body").asText());
        assertTrue(publisher.messages.isEmpty());
    }

    /** #750: сообщение из темы форума публикуется боту с номером темы; General - без. */
    @Test
    void groupMessageFromTopicCarriesThreadNum() throws Exception {
        Auth owner = register();
        User bot = users.save(User.createOfKind(UserKind.BOT, "mb" + sfx() + "bot", "Grp Bot", "hash"));
        Bot cfg = Bot.create(bot, null, null, "bot");
        cfg.setPrivacyMode(false);
        cfg.setCanJoinGroups(true);
        bots.save(cfg);
        com.fasterxml.jackson.databind.node.ObjectNode n = objectMapper.createObjectNode().put("type", "GROUP").put("title", "g" + sfx());
        n.putArray("participantIds").add(register().userId()).add(bot.getId().toString());
        String chat = json(mockMvc.perform(post("/api/chats").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(n.toString())).andExpect(status().isCreated()).andReturn()).get("id").asText();
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/chats/{c}/forum", chat)
                .header("Authorization", owner.bearer()).contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}"))
                .andExpect(status().isOk());
        String topic = json(mockMvc.perform(post("/api/chats/{c}/topics", chat).header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Т\"}")).andExpect(status().isCreated()).andReturn()).get("id").asText();
        publisher.messages.clear();

        mockMvc.perform(post("/api/chats/" + chat + "/messages").header("Authorization", owner.bearer())
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"в теме\",\"topicId\":\"" + topic + "\"}"))
                .andExpect(status().isCreated());
        send(owner, chat, "в General");

        assertEquals(2, publisher.messages.size());
        assertEquals(2L, publisher.messages.get(0).threadNum());
        assertNull(publisher.messages.get(1).threadNum());
    }
}
