package ru.spiritus.infrastructure.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.spiritus.application.port.out.CallEvent;
import ru.spiritus.application.port.out.CallEventPublisher;

/** #465: после коммита TX публикует call.* в RabbitMQ (ключ call.<type без префикса>); сбой брокера только логируется. */
@Component
public class RabbitCallEventPublisher implements CallEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RabbitCallEventPublisher.class);
    private final RabbitTemplate rabbitTemplate;

    public RabbitCallEventPublisher(RabbitTemplate rabbitTemplate) { this.rabbitTemplate = rabbitTemplate; }

    @Override
    public void publish(CallEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { doPublish(event); }
            });
        } else {
            doPublish(event);
        }
    }

    private void doPublish(CallEvent event) {
        try {
            // type уже содержит префикс «call.», он же — routing key (привязка call.#).
            rabbitTemplate.convertAndSend(RabbitConfig.EXCHANGE, event.type(), event);
        } catch (RuntimeException e) {
            log.warn("failed to publish {} for call {}: {}", event.type(), event.callId(), e.getMessage());
        }
    }
}
