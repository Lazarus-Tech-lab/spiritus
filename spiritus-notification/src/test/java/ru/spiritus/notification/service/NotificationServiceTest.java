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
    @Mock ru.spiritus.notification.port.out.MentionReader mentionReader;

    NotificationService service;
    UUID sender = UUID.randomUUID();
    UUID r1 = UUID.randomUUID();
    UUID r2 = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();
    UUID messageId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, participantReader, eventStreamService, mentionReader);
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
    void dispatchMarksMentionedRecipient() {
        // #25: payload для упомянутого получателя несёт mentioned=true (демон покажет уведомление даже мимо настроек типа).
        when(mentionReader.isMentioned(messageId, r1)).thenReturn(true);
        ru.spiritus.notification.domain.Notification n = new ru.spiritus.notification.domain.Notification(
                UUID.randomUUID(), r1, chatId, messageId, "message.created", false, Instant.now());

        service.dispatch(n);

        org.mockito.ArgumentCaptor<Object> payload = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(eventStreamService).publish(eq(r1), eq("notification.created"), payload.capture());
        org.junit.jupiter.api.Assertions.assertTrue(
                ((ru.spiritus.notification.web.dto.NotificationResponse) payload.getValue()).mentioned());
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
