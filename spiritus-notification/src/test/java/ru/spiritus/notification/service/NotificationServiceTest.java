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
    @Mock PushDispatcher pushDispatcher;
    @Mock ru.spiritus.notification.port.out.TopicMuteReader topicMuteReader;

    NotificationService service;
    UUID sender = UUID.randomUUID();
    UUID r1 = UUID.randomUUID();
    UUID r2 = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();
    UUID messageId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new NotificationService(notificationRepository, participantReader, eventStreamService, mentionReader, pushDispatcher, topicMuteReader);
    }

    private MessageCreatedEvent event() {
        return new MessageCreatedEvent(messageId, chatId, sender, "hi", Instant.now(), null);
    }

    @Test
    void createsNotificationForEveryoneExceptSenderAndDispatches() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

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
    void pushPingSentToAllUnmutedRecipients() {
        // #11: пуш-.ping {chatId, messageId} уходит всем получателям без mute; SSE-публикация не меняется.
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

        service.onMessageCreated(event());

        verify(pushDispatcher).sendToUser(r1, chatId, messageId);
        verify(pushDispatcher).sendToUser(r2, chatId, messageId);
        verify(pushDispatcher, times(2)).sendToUser(any(), any(), any());
    }

    @Test
    void pushPingSuppressedForMutedRecipient() {
        // #11: mute чата (#7/#85) подавляет пуш; SSE-событие при этом всё равно уходит.
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(participantReader.mutedUntilByUserId(chatId))
                .thenReturn(java.util.Map.of(r1, Instant.now().plusSeconds(3600)));

        service.onMessageCreated(event());

        verify(pushDispatcher, never()).sendToUser(eq(r1), any(), any());
        verify(pushDispatcher).sendToUser(r2, chatId, messageId);
        verify(eventStreamService, times(2)).publish(any(), eq("notification.created"), any());
    }

    @Test
    void topicMuteSuppressesPushAndMarksMutedForThatRecipientOnly() {
        // #621: тема замьючена у r1 - notification.created с muted=true, пуша нет; у r2 - как раньше.
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(topicMuteReader.mutedUntilByUserId(messageId, chatId))
                .thenReturn(java.util.Map.of(r1, Instant.now().plusSeconds(3600)));

        service.onMessageCreated(event());

        verify(pushDispatcher, never()).sendToUser(eq(r1), any(), any());
        verify(pushDispatcher).sendToUser(r2, chatId, messageId);
        org.mockito.ArgumentCaptor<Object> payload = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(eventStreamService).publish(eq(r1), eq("notification.created"), payload.capture());
        org.junit.jupiter.api.Assertions.assertTrue(((ru.spiritus.notification.web.dto.NotificationResponse) payload.getValue()).muted());
        verify(eventStreamService).publish(eq(r2), eq("notification.created"), payload.capture());
        org.junit.jupiter.api.Assertions.assertFalse(((ru.spiritus.notification.web.dto.NotificationResponse) payload.getValue()).muted());
    }

    @Test
    void expiredTopicMuteDoesNotSuppressPush() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(topicMuteReader.mutedUntilByUserId(messageId, chatId))
                .thenReturn(java.util.Map.of(r1, Instant.now().minusSeconds(60)));

        service.onMessageCreated(event());

        verify(pushDispatcher).sendToUser(r1, chatId, messageId);
    }

    /** #313: упоминания — одним запросом на сообщение, а не на каждого получателя. */
    @Test
    void mentionsLoadedOncePerMessage() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1, r2));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of());
        when(notificationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mentionReader.mentionedUserIds(messageId)).thenReturn(java.util.Set.of(r2));

        service.onMessageCreated(event());

        verify(mentionReader, times(1)).mentionedUserIds(messageId);
        verify(mentionReader, never()).isMentioned(any(), any());
        org.mockito.ArgumentCaptor<Object> payload = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(eventStreamService).publish(eq(r2), eq("notification.created"), payload.capture());
        org.junit.jupiter.api.Assertions.assertTrue(((ru.spiritus.notification.web.dto.NotificationResponse) payload.getValue()).mentioned());
    }

    @Test
    void duplicateEventIsIdempotent() {
        when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(sender, r1));
        when(notificationRepository.recipientIdsByMessageId(messageId)).thenReturn(java.util.Set.of(r1));

        var created = service.onMessageCreated(event());
        org.junit.jupiter.api.Assertions.assertTrue(created.isEmpty());
        verify(notificationRepository, never()).save(any());
        verify(notificationRepository, never()).saveAll(any());
        verify(eventStreamService, never()).publish(any(), anyString(), any());
    }
}
