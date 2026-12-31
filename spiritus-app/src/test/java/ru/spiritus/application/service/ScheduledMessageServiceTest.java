package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ScheduledMessageRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.ScheduledMessage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** #26 (B13): статусы, изоляция пачки и условные переходы отложенных сообщений. */
@ExtendWith(MockitoExtension.class)
class ScheduledMessageServiceTest {
    @Mock ScheduledMessageRepository repository;
    @Mock ChatRepository chatRepository;
    @Mock MessageService messageService;
    @Mock PlatformTransactionManager txManager;

    ScheduledMessageService service;
    UUID author = UUID.randomUUID();
    UUID chat = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ScheduledMessageService(repository, chatRepository, messageService, txManager);
    }

    private ScheduledMessage pending(UUID id) {
        return pending(id, null);
    }

    private ScheduledMessage pending(UUID id, UUID topic) {
        Instant now = Instant.now();
        return new ScheduledMessage(id, chat, author, "hi", null, topic, now.minusSeconds(1),
                ScheduledMessage.Status.PENDING, null, null, now, now);
    }

    @Test
    void topicIdIsPassedToSendMessage() {
        UUID id = UUID.randomUUID(), topic = UUID.randomUUID();
        when(repository.findDueIds(any(), any(), anyInt())).thenReturn(List.of(id));
        when(repository.claim(any(), any(), any())).thenReturn(true);
        when(repository.findById(id)).thenReturn(Optional.of(pending(id, topic)));
        Message sent = mock(Message.class);
        when(sent.getId()).thenReturn(UUID.randomUUID());
        when(messageService.sendMessage(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
                eq(topic))).thenReturn(sent);

        assertEquals(1, service.dispatchDue(Instant.now()));

        verify(messageService).sendMessage(eq(author), eq(chat), eq("hi"), any(), any(), any(), any(), any(),
                eq("sched:" + id), any(), any(), eq(topic));
    }

    @Test
    void failureOfOneRecordDoesNotStopTheBatch() {
        UUID bad = UUID.randomUUID(), good = UUID.randomUUID();
        when(repository.findDueIds(any(), any(), anyInt())).thenReturn(List.of(bad, good));
        when(repository.claim(any(), any(), any())).thenReturn(true);
        when(repository.findById(bad)).thenReturn(Optional.of(pending(bad)));
        when(repository.findById(good)).thenReturn(Optional.of(pending(good)));
        Message sent = mock(Message.class);
        UUID sentId = UUID.randomUUID();
        when(sent.getId()).thenReturn(sentId);
        when(messageService.sendMessage(any(), any(), any(), any(), any(), any(), any(), any(), eq("sched:" + bad), any(), any(), any()))
                .thenThrow(ApiException.forbidden("not a chat participant"));
        when(messageService.sendMessage(any(), any(), any(), any(), any(), any(), any(), any(), eq("sched:" + good), any(), any(), any()))
                .thenReturn(sent);

        assertEquals(1, service.dispatchDue(Instant.now()));

        verify(repository).markFailed(eq(bad), contains("participant"), any());
        verify(repository).markSent(eq(good), eq(sentId), any());
    }

    @Test
    void alreadyClaimedRecordIsSkipped() {
        UUID id = UUID.randomUUID();
        when(repository.findDueIds(any(), any(), anyInt())).thenReturn(List.of(id));
        when(repository.claim(any(), any(), any())).thenReturn(false);

        assertEquals(0, service.dispatchDue(Instant.now()));

        verifyNoInteractions(messageService);
    }

    @Test
    void updateOfNonPendingIsConflict() {
        UUID id = UUID.randomUUID();
        ScheduledMessage sent = new ScheduledMessage(id, chat, author, "hi", null, null, Instant.now(),
                ScheduledMessage.Status.SENT, UUID.randomUUID(), null, Instant.now(), Instant.now());
        when(repository.findById(id)).thenReturn(Optional.of(sent));

        assertThrows(ApiException.class, () -> service.update(author, chat, id, "new", null));
        assertThrows(ApiException.class, () -> service.cancel(author, chat, id));
        verify(repository, never()).editIfPending(any(), any(), any(), any());
    }

    @Test
    void lostRaceWithSchedulerIsConflict() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(pending(id)));
        when(repository.cancelIfPending(eq(id), any())).thenReturn(false);

        assertThrows(ApiException.class, () -> service.cancel(author, chat, id));
    }

    @Test
    void foreignRecordIsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.of(pending(id)));

        assertThrows(ApiException.class, () -> service.cancel(UUID.randomUUID(), chat, id));
    }

    @Test
    void createRejectsBadSendAtAndBody() {
        when(chatRepository.findChatById(chat)).thenReturn(Optional.empty());
        assertThrows(ApiException.class, () -> service.create(author, chat, "x", Instant.now().plus(Duration.ofHours(1)), null, null));
    }
}
