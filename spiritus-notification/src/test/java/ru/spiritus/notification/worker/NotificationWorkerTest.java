package ru.spiritus.notification.worker;

import com.rabbitmq.client.Channel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.notification.messaging.MessageCreatedEvent;
import ru.spiritus.notification.service.NotificationService;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationWorkerTest {
    @Mock NotificationService notificationService;
    @Mock Channel channel;

    @Test
    void acksAfterSuccessfulProcessing() throws Exception {
        NotificationWorker worker = new NotificationWorker(notificationService);
        var event = new MessageCreatedEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "hi", Instant.now(), null);
        worker.onMessage(event, channel, 7L);
        verify(channel).basicAck(7L, false);
        verify(channel, never()).basicNack(anyLong(), anyBoolean(), anyBoolean());
    }

    @Test
    void nacksToDlqOnFailure() throws Exception {
        NotificationWorker worker = new NotificationWorker(notificationService);
        var event = new MessageCreatedEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "hi", Instant.now(), null);
        when(notificationService.onMessageCreated(event)).thenThrow(new IllegalArgumentException("bad event"));
        worker.onMessage(event, channel, 9L);
        verify(channel).basicNack(9L, false, false);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }
}
