package ru.spiritus.infrastructure.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.Message;

/** После коммита TX публикует message.created в RabbitMQ; сбой брокера логируется и не откатывает уже закоммиченное сообщение. */
@Component
public class RabbitMessageEventPublisher implements MessageEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RabbitMessageEventPublisher.class);
    private final RabbitTemplate rabbitTemplate;

    public RabbitMessageEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void publishMessageCreated(Message message) {
        MessageCreatedEvent event = MessageCreatedEvent.from(message);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doPublish(event);
                }
            });
        } else {
            doPublish(event);
        }
    }

    @Override
    public void publishChatEvent(ChatEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doPublishChat(event);
                }
            });
        } else {
            doPublishChat(event);
        }
    }

    private void doPublishChat(ChatEvent event) {
        try {
            // chat.* / message.* — под существующую привязку chat.#; user.updated (#48) — своим префиксом user.#.
            String routingKey = event.type() != null && event.type().startsWith("user.")
                    ? event.type()
                    : RabbitConfig.CHAT_ROUTING_PREFIX + event.type();
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, routingKey, event);
        } catch (RuntimeException e) {
            log.warn("failed to publish {} for chat {}: {}", event.type(), event.chatId(), e.getMessage());
        }
    }

    private void doPublish(MessageCreatedEvent event) {
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, RabbitConfig.ROUTING_KEY, event);
        } catch (RuntimeException e) {
            log.error("failed to publish message.created for message {}: {}", event.id(), e.getMessage(), e);
        }
    }
}
