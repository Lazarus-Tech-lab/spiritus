package ru.spiritus.botapi;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Те же декларации, что в spiritus-app (RabbitConfig): совпадение аргументов обязательно, иначе PRECONDITION_FAILED.
 * Объявляем и здесь, чтобы bot-api мог стартовать раньше app.
 */
@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "spiritus.events";
    public static final String BOT_UPDATE_PREFIX = "bot.update.";
    public static final String BOT_UPDATES_QUEUE = "bot-updates";
    public static final String BOT_CALLBACK_ANSWERS_QUEUE = "bot-callback-answers";
    public static final String BOT_INLINE_ANSWERS_QUEUE = "bot-inline-answers";
    public static final int BOT_QUEUE_TTL_MS = 60_000;

    @Bean
    public TopicExchange spiritusEventsExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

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

    @Bean
    public Queue botInlineAnswersQueue() {
        return QueueBuilder.durable(BOT_INLINE_ANSWERS_QUEUE).withArgument("x-message-ttl", BOT_QUEUE_TTL_MS).build();
    }

    /**
     * #736: app кладёт в заголовок {@code __TypeId__} свои классы ({@code BotUpdatePublisher$MessageUpdate} и т.п.),
     * которых в bot-api нет. Слушатели принимают {@code JsonNode} — абстрактный тип, и без
     * {@code alwaysConvertToInferredType} конвертер шёл по заголовку и падал с ClassNotFoundException:
     * ни одно обновление не доходило до ботов.
     */
    @Bean
    public MessageConverter messageConverter() {
        Jackson2JsonMessageConverter c = new Jackson2JsonMessageConverter();
        c.setAlwaysConvertToInferredType(true);
        return c;
    }
}
