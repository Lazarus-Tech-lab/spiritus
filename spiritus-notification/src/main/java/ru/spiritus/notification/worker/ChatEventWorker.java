package ru.spiritus.notification.worker;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import ru.spiritus.notification.messaging.ChatEventMessage;
import ru.spiritus.notification.messaging.RabbitConfig;
import ru.spiritus.notification.service.ChatEventService;

import java.io.IOException;

/** Слушает очередь chat-events (#4) и рассылает события участникам по SSE; ошибка — событие отбрасывается (реалтайм не критичен). */
@Component
public class ChatEventWorker {
    private static final Logger log = LoggerFactory.getLogger(ChatEventWorker.class);
    private final ChatEventService chatEventService;

    public ChatEventWorker(ChatEventService chatEventService) {
        this.chatEventService = chatEventService;
    }

    @RabbitListener(queues = RabbitConfig.CHAT_EVENTS_QUEUE)
    public void onEvent(ChatEventMessage event, Channel channel,
                        @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            chatEventService.dispatch(event);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException e) {
            log.warn("chat event dropped ({}): {}", event == null ? null : event.type(), e.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
