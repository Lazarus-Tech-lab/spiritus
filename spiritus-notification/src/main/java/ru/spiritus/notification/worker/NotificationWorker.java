package ru.spiritus.notification.worker;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import ru.spiritus.notification.messaging.MessageCreatedEvent;
import ru.spiritus.notification.messaging.RabbitConfig;
import ru.spiritus.notification.service.NotificationService;

import java.io.IOException;

/** NotificationWorker: слушает RabbitMQ, идемпотентно вызывает NotificationService; ack после успеха, ошибка -> DLQ. */
@Component
public class NotificationWorker {
    private static final Logger log = LoggerFactory.getLogger(NotificationWorker.class);
    private final NotificationService notificationService;

    public NotificationWorker(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @RabbitListener(queues = RabbitConfig.QUEUE)
    public void onMessage(MessageCreatedEvent event, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            notificationService.onMessageCreated(event);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException e) {
            log.error("message.created processing failed (message={}), rejecting to DLQ: {}",
                    event == null ? null : event.id(), e.getMessage(), e);
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
