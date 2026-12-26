package ru.spiritus.notification.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.notification.messaging.ChatEventMessage;
import ru.spiritus.notification.port.out.ChatParticipantReader;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** #4: рассылка лёгких событий чата по SSE. */
@ExtendWith(MockitoExtension.class)
class ChatEventServiceTest {
    @Mock ChatParticipantReader participantReader;
    @Mock EventStreamService eventStreamService;

    ChatEventService service;
    UUID actor = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    UUID offline = UUID.randomUUID();
    UUID chatId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ChatEventService(participantReader, eventStreamService);
        lenient().when(participantReader.findUserIdsByChatId(chatId)).thenReturn(List.of(actor, other, offline));
        lenient().when(eventStreamService.isOnline(actor)).thenReturn(true);
        lenient().when(eventStreamService.isOnline(other)).thenReturn(true);
        lenient().when(eventStreamService.isOnline(offline)).thenReturn(false);
        lenient().when(eventStreamService.hasSubscribers()).thenReturn(true);
    }

    /** #313: на узле нет ни одной SSE-подписки — участники из БД не читаются. */
    @Test
    void noSubscribersSkipsParticipantQuery() {
        when(eventStreamService.hasSubscribers()).thenReturn(false);
        int sent = service.dispatch(new ChatEventMessage(ChatEventMessage.CHAT_TYPING, chatId, actor, null, java.time.Instant.now()));
        org.junit.jupiter.api.Assertions.assertEquals(0, sent);
        org.mockito.Mockito.verifyNoInteractions(participantReader);
    }

    @Test
    void typingGoesToOnlineParticipantsExceptActor() {
        ChatEventMessage e = new ChatEventMessage("chat.typing", chatId, actor, null, Instant.now());

        assertEquals(1, service.dispatch(e));

        verify(eventStreamService).publish(other, "chat.typing", e);
        verify(eventStreamService, never()).publish(eq(actor), anyString(), any());
        verify(eventStreamService, never()).publish(eq(offline), anyString(), any());
    }

    @Test
    void messageUpdatedAlsoReachesActorsOtherDevices() {
        ChatEventMessage e = new ChatEventMessage("message.updated", chatId, actor, UUID.randomUUID(), Instant.now());

        assertEquals(2, service.dispatch(e));

        verify(eventStreamService).publish(actor, "message.updated", e);
        verify(eventStreamService).publish(other, "message.updated", e);
    }

    @Test
    void reactionsEventIsDelivered() {
        // #9: message.reactions — известный тип, уходит онлайн-участникам вместе с автором.
        ChatEventMessage e = new ChatEventMessage("message.reactions", chatId, actor, UUID.randomUUID(), Instant.now());

        assertEquals(2, service.dispatch(e));

        verify(eventStreamService).publish(actor, "message.reactions", e);
        verify(eventStreamService).publish(other, "message.reactions", e);
    }

    @Test
    void unknownTypeIsRejected() {
        reset(participantReader);
        assertThrows(IllegalArgumentException.class,
                () -> service.dispatch(new ChatEventMessage("bogus.type", chatId, actor, null, Instant.now())));
        verifyNoInteractions(eventStreamService);
    }

    @Test
    void messageCreatedGoesOnlyToActorOtherDevices() {
        // #48: получатели уже получили notification.created; сюда — только автору (его другие устройства).
        ChatEventMessage e = new ChatEventMessage("message.created", chatId, actor, UUID.randomUUID(), Instant.now());

        assertEquals(1, service.dispatch(e));

        verify(eventStreamService).publish(actor, "message.created", e);
        verify(eventStreamService, never()).publish(eq(other), anyString(), any());
        verify(eventStreamService, never()).publish(eq(offline), anyString(), any());
    }

    @Test
    void chatUpdatedGoesToParticipantsIncludingActor() {
        ChatEventMessage e = new ChatEventMessage("chat.updated", chatId, actor, null, Instant.now());

        assertEquals(2, service.dispatch(e));

        verify(eventStreamService).publish(actor, "chat.updated", e);
        verify(eventStreamService).publish(other, "chat.updated", e);
    }

    @Test
    void chatUpdatedReachesExplicitRecipientsWhenParticipantsGone() {
        // #605: чат удалён — участников в БД нет, получатели пришли в событии; в SSE payload без recipientIds.
        UUID deletedChat = UUID.randomUUID();
        when(participantReader.findUserIdsByChatId(deletedChat)).thenReturn(List.of());
        ChatEventMessage e = new ChatEventMessage("chat.updated", deletedChat, actor, null, Instant.now(), List.of(actor, other, offline));

        assertEquals(2, service.dispatch(e));

        var expected = e.withoutRecipients();
        assertNull(expected.recipientIds());
        verify(eventStreamService).publish(actor, "chat.updated", expected);
        verify(eventStreamService).publish(other, "chat.updated", expected);
        verify(eventStreamService, never()).publish(eq(offline), anyString(), any());
    }

    @Test
    void explicitRecipientsAreMergedWithParticipantsWithoutDuplicates() {
        // #605: вышедший пользователь получает событие вместе с оставшимися участниками, без дублей.
        UUID leaver = UUID.randomUUID();
        when(eventStreamService.isOnline(leaver)).thenReturn(true);
        ChatEventMessage e = new ChatEventMessage("chat.updated", chatId, leaver, null, Instant.now(), List.of(leaver, other));

        assertEquals(3, service.dispatch(e));

        verify(eventStreamService, times(1)).publish(eq(other), anyString(), any());
        verify(eventStreamService).publish(leaver, "chat.updated", e.withoutRecipients());
    }

    @Test
    void userUpdatedGoesToSelfAndCoParticipants() {
        // #48: user.updated без chatId — адресаты: сам пользователь + собеседники по общим чатам, только онлайн.
        UUID coParticipant = UUID.randomUUID();
        when(participantReader.findCoParticipantUserIds(actor)).thenReturn(List.of(actor, coParticipant, offline));
        lenient().when(eventStreamService.isOnline(coParticipant)).thenReturn(true);
        ChatEventMessage e = new ChatEventMessage("user.updated", null, actor, null, Instant.now());

        assertEquals(2, service.dispatch(e));

        verify(eventStreamService).publish(actor, "user.updated", e);
        verify(eventStreamService).publish(coParticipant, "user.updated", e);
        verify(eventStreamService, never()).publish(eq(other), anyString(), any());
        verify(eventStreamService, never()).publish(eq(offline), anyString(), any());
    }
}
