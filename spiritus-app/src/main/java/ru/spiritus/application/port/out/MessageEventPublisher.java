package ru.spiritus.application.port.out;

import ru.spiritus.domain.Message;

/** Публикация message.created в RabbitMQ после коммита TX (arch_queue). */
public interface MessageEventPublisher {
    void publishMessageCreated(Message message);
}
