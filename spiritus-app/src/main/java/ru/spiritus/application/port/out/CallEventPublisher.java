package ru.spiritus.application.port.out;

/** Публикация событий звонков в RabbitMQ после коммита TX (#465); сбой брокера не откатывает переход состояния. */
public interface CallEventPublisher {
    void publish(CallEvent event);
}
