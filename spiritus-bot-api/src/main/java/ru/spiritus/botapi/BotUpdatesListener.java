package ru.spiritus.botapi;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Очередь bot-updates: событие app -> Telegram Update -> bot_updates -> пробуждение long polling. */
@Component
public class BotUpdatesListener {
    private static final Logger log = LoggerFactory.getLogger(BotUpdatesListener.class);

    private final UpdateMapper mapper;
    private final BotStore store;
    private final LongPollHub hub;
    private final WebhookDeliverer webhooks;

    public BotUpdatesListener(UpdateMapper mapper, BotStore store, LongPollHub hub, WebhookDeliverer webhooks) {
        this.mapper = mapper;
        this.store = store;
        this.hub = hub;
        this.webhooks = webhooks;
    }

    @RabbitListener(queues = RabbitConfig.BOT_UPDATES_QUEUE)
    public void onEvent(@Payload JsonNode body, @Header(AmqpHeaders.RECEIVED_ROUTING_KEY) String routingKey) {
        handle(routingKey, body);
    }

    /** Отдельно от Rabbit — для тестов. Ошибка одного события не должна зацикливать очередь (requeue) — только лог. */
    void handle(String routingKey, JsonNode body) {
        try {
            String type = routingKey != null && routingKey.startsWith(RabbitConfig.BOT_UPDATE_PREFIX)
                    ? routingKey.substring(RabbitConfig.BOT_UPDATE_PREFIX.length()) : routingKey;
            UpdateMapper.Mapped m = mapper.map(type, body);
            if (m == null) {
                log.debug("bot update skipped: {}", routingKey);
                return;
            }
            store.append(m.botUserId(), m.type(), m.payload(), Instant.now());
            hub.wake(m.botUserId());
            webhooks.wake(m.botUserId());
        } catch (RuntimeException e) {
            log.warn("failed to store bot update {}: {}", routingKey, e.getMessage());
        }
    }
}
