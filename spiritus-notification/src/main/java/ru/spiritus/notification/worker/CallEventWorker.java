package ru.spiritus.notification.worker;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import ru.spiritus.notification.messaging.CallEventMessage;
import ru.spiritus.notification.messaging.RabbitConfig;
import ru.spiritus.notification.service.CallEventService;

import java.io.IOException;

/** #465: слушает очередь spiritus.call-events и рассылает события звонков по SSE; ошибка — событие отбрасывается. */
@Component
public class CallEventWorker {
    private static final Logger log = LoggerFactory.getLogger(CallEventWorker.class);
    private final CallEventService callEventService;

    public CallEventWorker(CallEventService callEventService) { this.callEventService = callEventService; }

    @RabbitListener(queues = RabbitConfig.CALL_EVENTS_QUEUE)
    public void onEvent(CallEventMessage event, Channel channel,
                        @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        try {
            callEventService.dispatch(event);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException e) {
            log.warn("call event dropped ({}): {}", event == null ? null : event.type(), e.getMessage());
            channel.basicNack(deliveryTag, false, false);
        }
    }
}
