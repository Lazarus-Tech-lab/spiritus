package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #716: половина app сквозного пути на настоящем RabbitMQ: настоящий RabbitBotUpdatePublisher и слушатели ответов,
 * «бот» — заглушка-слушатель bot-updates, отвечающая JSON-ом в формате bot-api (см. AnswerPublishTest в spiritus-bot-api).
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "spring.rabbitmq.listener.simple.auto-startup=true",
        "spiritus.bots.callback-timeout-ms=3000",
        "spiritus.bots.inline-timeout-ms=3000"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BotRabbitRoundTripIntegrationTest {

    @Container
    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3.13-management");

    /** Заглушка бота: data/query "wrong" — отвечает с чужим id, остальное — по-человечески. */
    @TestConfiguration
    static class BotStubConfig {
        @Bean
        BotStub botStub(RabbitTemplate rabbit, ObjectMapper json) { return new BotStub(rabbit, json); }
    }

    static class BotStub {
        private final RabbitTemplate rabbit;
        private final ObjectMapper json;

        BotStub(RabbitTemplate rabbit, ObjectMapper json) { this.rabbit = rabbit; this.json = json; }

        /**
         * Тело разбираем сами из байтов: конвертер app по заголовку __TypeId__ восстановил бы record из
         * BotUpdatePublisher, а настоящий bot-api этих классов не знает и читает голый JSON.
         */
        @RabbitListener(queues = "bot-updates")
        public void onUpdate(org.springframework.amqp.core.Message raw) throws java.io.IOException {
            String key = raw.getMessageProperties().getReceivedRoutingKey();
            JsonNode body = json.readTree(raw.getBody());
            switch (key) {
                case "bot.update.callback_query" -> {
                    boolean wrong = "wrong".equals(body.path("data").asText());
                    ObjectNode a = json.createObjectNode();
                    a.put("callbackId", wrong ? UUID.randomUUID().toString() : body.get("callbackId").asText());
                    a.put("text", "Принято " + body.path("data").asText());
                    a.put("showAlert", true);
                    a.put("url", "https://t.me/x");
                    send("bot-callback-answers", a);
                }
                case "bot.update.inline_query" -> {
                    boolean wrong = "wrong".equals(body.path("query").asText());
                    ObjectNode a = json.createObjectNode();
                    a.put("queryId", wrong ? UUID.randomUUID().toString() : body.get("queryId").asText());
                    a.putArray("results").addObject().put("type", "article").put("id", "a1").put("title", "T")
                            .putObject("message").put("text", "hello " + body.path("query").asText());
                    a.put("cacheTime", 30);
                    send("bot-inline-answers", a);
                }
                default -> { }
            }
        }

        /** Голый JSON без __TypeId__ — так публикует настоящий bot-api. */
        private void send(String queue, ObjectNode body) throws java.io.IOException {
            MessageProperties p = new MessageProperties();
            p.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            p.setContentEncoding("UTF-8");
            rabbit.send(queue, new org.springframework.amqp.core.Message(json.writeValueAsBytes(body), p));
        }
    }

    private static final String MARKUP =
            "{\"inline_keyboard\":[[{\"text\":\"Да\",\"callback_data\":\"yes\"},{\"text\":\"Нет\",\"callback_data\":\"wrong\"}]]}";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired UserRepository users;
    @Autowired BotRepository bots;
    @Autowired MessageRepository messages;

    private record Setup(String token, User bot, String chatId) {}

    private String sfx() { return UUID.randomUUID().toString().substring(0, 6); }

    private Setup setup() throws Exception {
        String name = "rt" + sfx();
        MvcResult r = mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + name + "\",\"displayName\":\"" + name + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn();
        String token = objectMapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
        User u = users.save(User.createOfKind(UserKind.BOT, "rb" + sfx() + "bot", "RT Bot", "hash"));
        Bot bot = Bot.create(u, null, null, "round trip bot");
        bot.configureInline(true, "Искать...");
        bots.save(bot);
        String chatId = objectMapper.readTree(mockMvc.perform(post("/api/chats").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + u.getId() + "\"]}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        return new Setup(token, u, chatId);
    }

    private ResultActions finish(ResultActions actions) throws Exception {
        MvcResult r = actions.andReturn();
        if (!r.getRequest().isAsyncStarted()) return actions;
        r.getAsyncResult(10000);
        return mockMvc.perform(asyncDispatch(r));
    }

    private ResultActions pressCallback(Setup s, String data) throws Exception {
        Message m = messages.save(Message.create(UUID.fromString(s.chatId()), s.bot().getId(), "pick").withReplyMarkup(MARKUP));
        return finish(mockMvc.perform(post("/api/chats/{c}/messages/{m}/callback", s.chatId(), m.getId())
                .header("Authorization", "Bearer " + s.token()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"data\":\"" + data + "\"}")));
    }

    private ResultActions inline(Setup s, String q) throws Exception {
        return finish(mockMvc.perform(get("/api/inline").header("Authorization", "Bearer " + s.token())
                .param("botUsername", s.bot().getUsername()).param("q", q).param("chatId", s.chatId())));
    }

    @Test
    void callbackRoundTrip() throws Exception {
        pressCallback(setup(), "yes").andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Принято yes"))
                .andExpect(jsonPath("$.showAlert").value(true))
                .andExpect(jsonPath("$.url").value("https://t.me/x"));
    }

    @Test
    void callbackWithForeignIdTimesOutEmpty() throws Exception {
        pressCallback(setup(), "wrong").andExpect(status().isOk()).andExpect(content().json("{}", true));
    }

    @Test
    void inlineRoundTrip() throws Exception {
        inline(setup(), "кот").andExpect(status().isOk())
                .andExpect(jsonPath("$.queryId").exists())
                .andExpect(jsonPath("$.results.length()").value(1))
                .andExpect(jsonPath("$.results[0].id").value("a1"))
                .andExpect(jsonPath("$.results[0].message.text").value("hello кот"));
    }

    @Test
    void inlineWithForeignIdTimesOutEmpty() throws Exception {
        inline(setup(), "wrong").andExpect(status().isOk()).andExpect(content().json("{\"results\":[]}", true));
    }
}
