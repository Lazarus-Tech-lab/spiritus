package ru.spiritus.infrastructure.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Exchange spiritus.events, routing key message.created; durable очередь notifications + DLQ. */
@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "spiritus.events";
    public static final String ROUTING_KEY = "message.created";
    public static final String QUEUE = "notifications";
    public static final String DLX = "spiritus.dlx";
    public static final String DLQ = "notifications.dlq";
    /** События чата (#4): ключ chat.<type>, очередь без DLQ, TTL 30 с — устаревший реалтайм не нужен. */
    public static final String CHAT_ROUTING_PREFIX = "chat.";
    public static final String CHAT_EVENTS_QUEUE = "chat-events";
    public static final int CHAT_EVENTS_TTL_MS = 30_000;
    /** Пользовательские события (#48): user.updated — ключ user.<type> в ту же очередь chat-events. */
    public static final String USER_ROUTING_PREFIX = "user.";

    @Bean
    public TopicExchange spiritusEventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange spiritusDlx() {
        return new DirectExchange(DLX, true, false);
    }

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
        return BindingBuilder.bind(chatEventsQueue()).to(spiritusEventsExchange()).with(CHAT_ROUTING_PREFIX + "#");
    }

    @Bean
    public Binding userEventsBinding() {
        return BindingBuilder.bind(chatEventsQueue()).to(spiritusEventsExchange()).with(USER_ROUTING_PREFIX + "#");
    }

    /** Звонки (#465): ключ call.<type>, очередь без DLQ, TTL 30 с; та же декларация в spiritus-notification. */
    public static final String CALL_ROUTING_PREFIX = "call.";
    public static final String CALL_EVENTS_QUEUE = "spiritus.call-events";
    public static final int CALL_EVENTS_TTL_MS = 30_000;

    @Bean
    public Queue callEventsQueue() {
        return QueueBuilder.durable(CALL_EVENTS_QUEUE).withArgument("x-message-ttl", CALL_EVENTS_TTL_MS).build();
    }

    @Bean
    public Binding callEventsBinding() {
        return BindingBuilder.bind(callEventsQueue()).to(spiritusEventsExchange()).with(CALL_ROUTING_PREFIX + "#");
    }

    /** Боты (#690): обновления боту (ключ bot.update.<тип>) и ответы ботов на нажатия кнопок; очереди только в app. */
    public static final String BOT_UPDATE_PREFIX = "bot.update.";
    public static final String BOT_UPDATES_QUEUE = "bot-updates";
    public static final String BOT_CALLBACK_ANSWERS_QUEUE = "bot-callback-answers";
    public static final int BOT_QUEUE_TTL_MS = 60_000;

    @Bean
    public Queue botUpdatesQueue() {
        return QueueBuilder.durable(BOT_UPDATES_QUEUE).withArgument("x-message-ttl", BOT_QUEUE_TTL_MS).build();
    }

    @Bean
    public Binding botUpdatesBinding() {
        return BindingBuilder.bind(botUpdatesQueue()).to(spiritusEventsExchange()).with(BOT_UPDATE_PREFIX + "#");
    }

    @Bean
    public Queue botCallbackAnswersQueue() {
        return QueueBuilder.durable(BOT_CALLBACK_ANSWERS_QUEUE).withArgument("x-message-ttl", BOT_QUEUE_TTL_MS).build();
    }

    /** #700: ответы ботов на inline-запросы (аналог bot-callback-answers). */
    public static final String BOT_INLINE_ANSWERS_QUEUE = "bot-inline-answers";

    @Bean
    public Queue botInlineAnswersQueue() {
        return QueueBuilder.durable(BOT_INLINE_ANSWERS_QUEUE).withArgument("x-message-ttl", BOT_QUEUE_TTL_MS).build();
    }

    @Bean
    public Queue notificationsDlq() {
        return QueueBuilder.durable(DLQ).build();
    }

    @Bean
    public Binding notificationsBinding() {
        return BindingBuilder.bind(notificationsQueue()).to(spiritusEventsExchange()).with(ROUTING_KEY);
    }

    @Bean
    public Binding notificationsDlqBinding() {
        return BindingBuilder.bind(notificationsDlq()).to(spiritusDlx()).with(DLQ);
    }

    // --- Медиа-обработка (опциональный воркер): приоритеты + задержка видео через TTL-очередь ---

    public static final String MEDIA_EXCHANGE = "spiritus.media";
    public static final String MEDIA_QUEUE = "media-processing";
    public static final String MEDIA_DELAY_QUEUE = "media-delay";
    public static final String MEDIA_DLQ = "media-processing.dlq";
    public static final String MEDIA_DLX = "spiritus.media.dlx";

    @Bean
    public TopicExchange spiritusMediaExchange() {
        return new TopicExchange(MEDIA_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange spiritusMediaDlx() {
        return new DirectExchange(MEDIA_DLX, true, false);
    }

    @Bean
    public Queue mediaProcessingQueue() {
        return QueueBuilder.durable(MEDIA_QUEUE)
                .withArgument("x-max-priority", 10)
                .withArgument("x-dead-letter-exchange", MEDIA_DLX)
                .withArgument("x-dead-letter-routing-key", MEDIA_DLQ)
                .build();
    }

    @Bean
    public Queue mediaDelayQueue() {
        return QueueBuilder.durable(MEDIA_DELAY_QUEUE)
                .withArgument("x-message-ttl", 30 * 60 * 1000)
                .withArgument("x-dead-letter-exchange", MEDIA_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", "media.video")
                .build();
    }

    @Bean
    public Queue mediaDlq() {
        return QueueBuilder.durable(MEDIA_DLQ).build();
    }

    @Bean
    public Binding mediaImageBinding() {
        return BindingBuilder.bind(mediaProcessingQueue()).to(spiritusMediaExchange()).with("media.image");
    }

    @Bean
    public Binding mediaAudioBinding() {
        return BindingBuilder.bind(mediaProcessingQueue()).to(spiritusMediaExchange()).with("media.audio");
    }

    @Bean
    public Binding mediaVideoBinding() {
        return BindingBuilder.bind(mediaProcessingQueue()).to(spiritusMediaExchange()).with("media.video");
    }

    @Bean
    public Binding mediaDelayBinding() {
        return BindingBuilder.bind(mediaDelayQueue()).to(spiritusMediaExchange()).with("media.delayed");
    }

    @Bean
    public Binding mediaDlqBinding() {
        return BindingBuilder.bind(mediaDlq()).to(spiritusMediaDlx()).with(MEDIA_DLQ);
    }

    @Bean
    public MessageConverter jacksonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        return template;
    }
}
