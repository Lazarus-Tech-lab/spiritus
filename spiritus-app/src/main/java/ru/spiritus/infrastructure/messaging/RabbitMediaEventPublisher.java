package ru.spiritus.infrastructure.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.spiritus.application.port.out.MediaEventPublisher;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.AttachmentKind;

/** После коммита загрузки ставит задачу в media-processing: IMAGE high/сразу, AUDIO normal, VIDEO — через delay-очередь (TTL 30 мин). */
@Component
public class RabbitMediaEventPublisher implements MediaEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(RabbitMediaEventPublisher.class);
    private final RabbitTemplate rabbitTemplate;

    public RabbitMediaEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void enqueueProcessing(Attachment attachment) {
        MediaTaskEvent event = MediaTaskEvent.of(attachment);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { doPublish(attachment, event); }
            });
        } else {
            doPublish(attachment, event);
        }
    }

    private void doPublish(Attachment attachment, MediaTaskEvent event) {
        try {
            AttachmentKind kind = attachment.getKind();
            String routingKey;
            int priority;
            if (kind == AttachmentKind.IMAGE) {
                routingKey = "media.image";
                priority = 9;
            } else if (kind == AttachmentKind.VIDEO) {
                routingKey = "media.delayed";
                priority = 1;
            } else {
                routingKey = "media.audio";
                priority = 5;
            }
            MessagePostProcessor priorityPostProcessor = message -> {
                message.getMessageProperties().setPriority(priority);
                return message;
            };
            rabbitTemplate.convertAndSend(RabbitConfig.MEDIA_EXCHANGE, routingKey, event, priorityPostProcessor);
        } catch (RuntimeException e) {
            log.error("failed to enqueue media task for attachment {}: {}", attachment.getId(), e.getMessage(), e);
        }
    }
}
