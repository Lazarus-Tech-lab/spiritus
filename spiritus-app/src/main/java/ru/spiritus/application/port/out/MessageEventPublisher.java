package ru.spiritus.application.port.out;

import ru.spiritus.domain.Message;

/** Публикация событий в RabbitMQ после коммита TX (arch_queue): message.created и лёгкие события чата (#4). */
public interface MessageEventPublisher {
    void publishMessageCreated(Message message);

    /** Событие чата (правка, удаление, прочтение, «печатает…»); после коммита TX, если она есть. */
    void publishChatEvent(ChatEvent event);
}
