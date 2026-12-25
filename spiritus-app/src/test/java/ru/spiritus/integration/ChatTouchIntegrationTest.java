package ru.spiritus.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.service.MessageService;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #575: ленивый touch chats.updated_at — условный UPDATE, без дедлоков при параллельных отправках. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ChatTouchIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ChatRepository chatRepository;
    @Autowired MessageService messageService;

    private JsonNode json(MvcResult r) throws Exception { return objectMapper.readTree(r.getResponse().getContentAsString()); }

    private JsonNode register(String prefix) throws Exception {
        String username = prefix + UUID.randomUUID().toString().substring(0, 6);
        return json(mockMvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\"password123\"}"))
                .andExpect(status().isCreated()).andReturn());
    }

    private UUID directChat(JsonNode alice, JsonNode bob) throws Exception {
        return UUID.fromString(json(mockMvc.perform(post("/api/chats")
                .header("Authorization", "Bearer " + alice.get("accessToken").asText())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"DIRECT\",\"participantIds\":[\"" + bob.get("id").asText() + "\"]}"))
                .andReturn()).get("id").asText());
    }

    @Test
    void touchIsConditional() throws Exception {
        JsonNode alice = register("ta");
        UUID chatId = directChat(alice, register("tb"));
        Instant base = Instant.now().plus(Duration.ofHours(1));

        chatRepository.touchChatIfStale(chatId, base);
        assertEquals(base.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());

        // в пределах 5 с — строка не меняется
        chatRepository.touchChatIfStale(chatId, base.plusSeconds(3));
        assertEquals(base.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());

        // старше 5 с — обновляется
        Instant later = base.plusSeconds(6);
        chatRepository.touchChatIfStale(chatId, later);
        assertEquals(later.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());

        // пропущенный touch догоняется спустя ~5 с (хвостовой), порядок списка не застревает
        Instant skipped = later.plusSeconds(2);
        chatRepository.touchChatIfStale(chatId, skipped);
        assertEquals(later.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline
                && chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli() != skipped.toEpochMilli()) {
            Thread.sleep(200);
        }
        assertEquals(skipped.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());
        later = skipped;

        // более старое время никогда не откатывает updated_at назад
        chatRepository.touchChatIfStale(chatId, base.minusSeconds(60));
        assertEquals(later.toEpochMilli(), chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt().toEpochMilli());
    }

    @Test
    void parallelSendsDoNotDeadlockAndKeepChatFresh() throws Exception {
        JsonNode alice = register("pa");
        UUID aliceId = UUID.fromString(alice.get("id").asText());
        UUID chatId = directChat(alice, register("pb"));
        Instant before = Instant.now();

        int n = 12;
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> messageService.sendMessage(aliceId, chatId, "m" + idx, List.of(), null, null, null)));
            }
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        Instant updated = chatRepository.findChatById(chatId).orElseThrow().getUpdatedAt();
        assertFalse(updated.isBefore(before.minusSeconds(1)), "updated_at должен быть обновлён отправкой");
        assertTrue(Duration.between(updated, Instant.now()).compareTo(Duration.ofSeconds(5)) <= 0, "отставание не более 5 с");
    }
}
