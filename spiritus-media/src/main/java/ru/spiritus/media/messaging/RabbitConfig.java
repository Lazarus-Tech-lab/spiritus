package ru.spiritus.media.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Та же топология, что декларирует spiritus-app: spiritus.media, media-processing (приоритеты), media-delay (TTL 30 мин для VIDEO), DLQ. */
@Configuration
public class RabbitConfig {
    public static final String MEDIA_EXCHANGE = "spiritus.media";
    public static final String MEDIA_QUEUE = "media-processing";
    public static final String MEDIA_DELAY_QUEUE = "media-delay";
    public static final String MEDIA_DLQ = "media-processing.dlq";
    public static final String MEDIA_DLX = "spiritus.media.dlx";

    @Bean
    public TopicExchange spiritusMediaExchange() { return new TopicExchange(MEDIA_EXCHANGE, true, false); }

    @Bean
    public DirectExchange spiritusMediaDlx() { return new DirectExchange(MEDIA_DLX, true, false); }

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
    public Queue mediaDlq() { return QueueBuilder.durable(MEDIA_DLQ).build(); }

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
    public Jackson2JsonMessageConverter jacksonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                         @Qualifier("jacksonMessageConverter") Jackson2JsonMessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(converter);
        return template;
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
        factory.setConcurrentConsumers(1);
        factory.setMaxConcurrentConsumers(1);
        return factory;
    }
}
