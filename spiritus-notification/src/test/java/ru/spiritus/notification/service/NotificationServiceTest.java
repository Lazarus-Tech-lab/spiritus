package ru.spiritus.notification.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.notification.messaging.MessageCreatedEvent;
import ru.spiritus.notification.port.out.ChatParticipantReader;
import ru.spiritus.notification.port.out.NotificationRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {
    @Mock NotificationRepository notificationRepository;
    @Mock ChatParticipantReader participantReader;
    @Mock EventStreamService eventStreamService;

    NotificationService service;
    UUID sender = UUID.randomUUID();
    UUID r1 = UUID.randomUUID();
    UUID r2 = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();
    UUID messageId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, participantReader, eventStreamService);
    }

    private MessageCreatedEvent event() {
        return new MessageCreatedEvent(messageId, chatId, sender, "hi", Instant.now(), null);
    }

    @Test
    void createsNotificationForEveryoneExceptSenderAndDispatches() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.existsByMessageIdAndRecipientId(messageId, r1)).thenReturn(false);
        when(notificationRepository.existsByMessageIdAndRecipientId(messageId, r2)).thenReturn(false);
        when(notificationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var created = service.onMessageCreated(event());
        org.junit.jupiter.api.Assertions.assertEquals(2, created.size());
        verify(eventStreamService, times(2)).publish(any(), eq("notification.created"), any());
    }

    @Test
    void duplicateEventIsIdempotent() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1));
        when(notificationRepository.existsByMessageIdAndRecipientId(messageId, r1)).thenReturn(true);

        var created = service.onMessageCreated(event());
        org.junit.jupiter.api.Assertions.assertTrue(created.isEmpty());
        verify(notificationRepository, never()).save(any());
        verify(eventStreamService, never()).publish(any(), anyString(), any());
    }
}
