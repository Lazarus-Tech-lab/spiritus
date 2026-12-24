package ru.spiritus.notification.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Та же топология, что в основном приложении: spiritus.events/message.created -> notifications (+DLQ). Ручной ack. */
@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "spiritus.events";
    public static final String ROUTING_KEY = "message.created";
    public static final String QUEUE = "notifications";
    public static final String DLX = "spiritus.dlx";
    public static final String DLQ = "notifications.dlq";
    /** События чата (#4): та же декларация, что в основном приложении (аргументы обязаны совпадать). */
    public static final String CHAT_EVENTS_QUEUE = "chat-events";
    public static final int CHAT_EVENTS_TTL_MS = 30_000;
    /** Пользовательские события (#48): та же декларация, что в основном приложении (очередь та же, вторая привязка). */
    public static final String USER_ROUTING_PREFIX = "user.";

    @Bean
    public TopicExchange spiritusEventsExchange() { return new TopicExchange(EXCHANGE, true, false); }

    @Bean
    public DirectExchange spiritusDlx() { return new DirectExchange(DLX, true, false); }

    @Bean
    public Queue notificationsQueue() {
        return QueueBuilder.durable(QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", DLQ)
                .build();
    }

    @Bean
    public Queue chatEventsQueue() {
        return QueueBuilder.durable(CHAT_EVENTS_QUEUE).withArgument("x-message-ttl", CHAT_EVENTS_TTL_MS).build();
    }

    @Bean
    public Binding chatEventsBinding() {
        return BindingBuilder.bind(chatEventsQueue()).to(spiritusEventsExchange()).with("chat.#");
    }

    @Bean
    public Binding userEventsBinding() {
        return BindingBuilder.bind(chatEventsQueue()).to(spiritusEventsExchange()).with(USER_ROUTING_PREFIX + "#");
    }

    /** Звонки (#465): та же декларация, что в основном приложении (аргументы обязаны совпадать). */
    public static final String CALL_EVENTS_QUEUE = "spiritus.call-events";
    public static final int CALL_EVENTS_TTL_MS = 30_000;

    @Bean
    public Queue callEventsQueue() {
        return QueueBuilder.durable(CALL_EVENTS_QUEUE).withArgument("x-message-ttl", CALL_EVENTS_TTL_MS).build();
    }

    @Bean
    public Binding callEventsBinding() {
        return BindingBuilder.bind(callEventsQueue()).to(spiritusEventsExchange()).with("call.#");
    }

    @Bean
    public Queue notificationsDlq() { return QueueBuilder.durable(DLQ).build(); }

    @Bean
    public Binding notificationsBinding() {
        return BindingBuilder.bind(notificationsQueue()).to(spiritusEventsExchange()).with(ROUTING_KEY);
    }

    @Bean
    public Binding notificationsDlqBinding() {
        return BindingBuilder.bind(notificationsDlq()).to(spiritusDlx()).with(DLQ);
    }

    @Bean
    public Jackson2JsonMessageConverter jacksonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean(name = "rabbitListenerContainerFactory")
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory,
            @Qualifier("jacksonMessageConverter") Jackson2JsonMessageConverter converter) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(converter);
        factory.setAcknowledgeMode(org.springframework.amqp.core.AcknowledgeMode.MANUAL);
        factory.setDefaultRequeueRejected(false);
        // #313: SSE отправляется в полосах (EventStreamService), консьюмер не блокируется — держим без подтверждения
        // не больше 50 сообщений (по умолчанию 250). Консьюмер один: события одного чата — по порядку.
        factory.setPrefetchCount(50);
        return factory;
    }
}
