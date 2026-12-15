package ru.spiritus.notification.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.notification.port.out.LastSeenWriter;
import ru.spiritus.notification.port.out.PresencePort;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventStreamServiceTest {
    @Mock PresencePort presencePort;
    @Mock LastSeenWriter lastSeenWriter;

    EventStreamService service;
    UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new EventStreamService(presencePort, lastSeenWriter);
    }

    @Test
    void subscribeSetsPresenceAndHeartbeatRenewsIt() {
        var emitter = service.subscribe(user);
        assertNotNull(emitter);
        assertEquals(1, service.subscriptionCount(user));
        assertTrue(service.isOnline(user));
        verify(presencePort, times(1)).touch(user);
        verify(presencePort, never()).delete(any());

        service.publish(user, "notification.created", java.util.Map.of("x", 1));
        service.heartbeat();
        verify(presencePort, times(2)).touch(user);
    }

    @Test
    void publishToOfflineUserIsNoOp() {
        service.publish(UUID.randomUUID(), "notification.created", java.util.Map.of());
        assertEquals(0, service.subscriptionCount(UUID.randomUUID()));
        verify(presencePort, never()).touch(any());
    }

    @Test
    void lastDisconnectDeletesPresenceAndMarksSeen() {
        var emitter = service.subscribe(user);
        service.onDisconnect(user, emitter);
        assertEquals(0, service.subscriptionCount(user));
        verify(presencePort).delete(user);
        verify(lastSeenWriter).markSeen(eq(user), any(Instant.class));
    }
}
