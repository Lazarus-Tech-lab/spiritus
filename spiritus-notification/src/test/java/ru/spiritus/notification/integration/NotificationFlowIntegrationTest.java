package ru.spiritus.notification.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import ru.spiritus.notification.messaging.MessageCreatedEvent;
import ru.spiritus.notification.service.NotificationService;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NotificationFlowIntegrationTest {

    @Autowired NotificationService notificationService;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired MockMvc mockMvc;

    @Test
    void messageCreatedCreatesIdempotentNotifications() {
        UUID chatId = UUID.randomUUID();
        UUID sender = UUID.randomUUID();
        UUID r1 = UUID.randomUUID();
        UUID r2 = UUID.randomUUID();
        insertParticipant(chatId, sender);
        insertParticipant(chatId, r1);
        insertParticipant(chatId, r2);

        UUID messageId = UUID.randomUUID();
        var event = new MessageCreatedEvent(messageId, chatId, sender, "hi", Instant.now(), null);
        var created = notificationService.onMessageCreated(event);
        assertEquals(2, created.size());
        assertEquals(1, notificationService.listUnread(r1).size());
        assertEquals(0, notificationService.listUnread(sender).size());

        // повторная доставка того же события — без дублей
        var again = notificationService.onMessageCreated(event);
        assertTrue(again.isEmpty());
        Integer count = jdbcTemplate.queryForObject(
                "select count(*) from notifications where message_id = ?", Integer.class, messageId);
        assertEquals(2, count);
    }

    @Test
    void sseStreamRequiresAuthAndStarts() throws Exception {
        mockMvc.perform(get("/api/events/stream"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("err_unauthorized"));

        String token = ru.spiritus.notification.security.JwtVerifierTestSupport.token(UUID.randomUUID(), "alice");
        mockMvc.perform(get("/api/events/stream").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted());

        // query fallback для браузерного EventSource
        mockMvc.perform(get("/api/events/stream").param("access_token", token))
                .andExpect(status().isOk())
                .andExpect(request().asyncStarted());
    }

    @Test
    void sseSnapshotBatchedOnlyWithSnapshotParam() throws Exception {
        UUID chatId = UUID.randomUUID();
        UUID sender = UUID.randomUUID();
        UUID reader = UUID.randomUUID();
        insertParticipant(chatId, sender);
        insertParticipant(chatId, reader);
        for (int i = 0; i < 2; i++) {
            notificationService.onMessageCreated(
                    new MessageCreatedEvent(UUID.randomUUID(), chatId, sender, "hi" + i, Instant.now(), null));
        }
        String token = ru.spiritus.notification.security.JwtVerifierTestSupport.token(reader, "bob");

        // старый клиент: отдельные notification.created, без snapshot
        String legacy = mockMvc.perform(get("/api/events/stream").header("Authorization", "Bearer " + token))
                .andExpect(request().asyncStarted())
                .andReturn().getResponse().getContentAsString();
        assertEquals(2, legacy.split("event:notification.created", -1).length - 1);
        assertFalse(legacy.contains("notification.snapshot"));

        // новый клиент: один массив
        String batched = mockMvc.perform(get("/api/events/stream").param("snapshot", "1")
                        .header("Authorization", "Bearer " + token))
                .andExpect(request().asyncStarted())
                .andReturn().getResponse().getContentAsString();
        assertEquals(1, batched.split("event:notification.snapshot", -1).length - 1);
        assertFalse(batched.contains("notification.created"));
        assertTrue(batched.contains("data:[{"));
    }

    private void insertParticipant(UUID chatId, UUID userId) {
        jdbcTemplate.update(
                "insert into chat_participants(id, chat_id, user_id, role, joined_at, last_read_at) values (?,?,?,?,?,?)",
                UUID.randomUUID(), chatId, userId, "MEMBER", Timestamp.from(Instant.now()), null);
    }
}
