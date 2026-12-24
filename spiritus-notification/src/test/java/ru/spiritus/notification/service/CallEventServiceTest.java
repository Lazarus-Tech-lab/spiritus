package ru.spiritus.notification.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.notification.messaging.CallEventMessage;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** #465: адресация событий звонка — всем устройствам пользователя или конкретной сессии. */
@ExtendWith(MockitoExtension.class)
class CallEventServiceTest {
    @Mock EventStreamService streams;

    CallEventService service;
    UUID caller = UUID.randomUUID();
    UUID callee = UUID.randomUUID();
    UUID offline = UUID.randomUUID();
    UUID session = UUID.randomUUID();
    UUID callId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new CallEventService(streams);
        lenient().when(streams.hasSubscribers()).thenReturn(true);
        lenient().when(streams.isOnline(caller)).thenReturn(true);
        lenient().when(streams.isOnline(callee)).thenReturn(true);
        lenient().when(streams.isOnline(offline)).thenReturn(false);
    }

    private CallEventMessage event(String type, List<CallEventMessage.Target> targets) {
        return new CallEventMessage(type, callId, UUID.randomUUID(), caller, caller, "RINGING", null, false, null,
                null, null, null, null, null, Instant.now(), targets);
    }

    @Test
    void allDevicesOfEveryTarget() {
        int sent = service.dispatch(event(CallEventMessage.ACCEPTED, List.of(
                new CallEventMessage.Target(caller, null), new CallEventMessage.Target(callee, null),
                new CallEventMessage.Target(offline, null))));
        assertEquals(2, sent);
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(streams).publish(eq(caller), eq("call.accepted"), payload.capture());
        verify(streams).publish(eq(callee), eq("call.accepted"), any());
        verify(streams, never()).publish(eq(offline), any(), any());
        assertNull(((CallEventMessage) payload.getValue()).targets(), "adresaty ne utekayut v SSE");
    }

    @Test
    void signalGoesOnlyToThatSession() {
        when(streams.publishToSession(eq(callee), eq(session), eq("call.signal"), any())).thenReturn(true);
        int sent = service.dispatch(event(CallEventMessage.SIGNAL, List.of(new CallEventMessage.Target(callee, session))));
        assertEquals(1, sent);
        verify(streams, never()).publish(any(), any(), any());
    }

    @Test
    void signalToAbsentSessionIsNotCounted() {
        when(streams.publishToSession(any(), any(), any(), any())).thenReturn(false);
        assertEquals(0, service.dispatch(event(CallEventMessage.SIGNAL, List.of(new CallEventMessage.Target(callee, session)))));
    }

    @Test
    void noSubscribersSkipsEverything() {
        when(streams.hasSubscribers()).thenReturn(false);
        assertEquals(0, service.dispatch(event(CallEventMessage.INCOMING, List.of(new CallEventMessage.Target(callee, null)))));
        verify(streams, never()).publish(any(), any(), any());
    }

    @Test
    void unknownOrIncompleteIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.dispatch(event("call.bogus", List.of())));
        assertThrows(IllegalArgumentException.class, () -> service.dispatch(event(CallEventMessage.ENDED, null)));
        assertThrows(IllegalArgumentException.class, () -> service.dispatch(null));
    }
}
