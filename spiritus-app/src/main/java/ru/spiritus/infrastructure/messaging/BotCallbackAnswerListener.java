package ru.spiritus.infrastructure.messaging;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import ru.spiritus.application.service.BotCallbackService;

import java.util.UUID;

/** #690: ответы ботов на нажатия кнопок (очередь bot-callback-answers) завершают ожидание в {@link BotCallbackService}. */
@Component
public class BotCallbackAnswerListener {
    /** Тело сообщения очереди: {@code {callbackId, text, showAlert, url}}. */
    public record AnswerMessage(UUID callbackId, String text, boolean showAlert, String url) {}

    private final BotCallbackService callbacks;

    public BotCallbackAnswerListener(BotCallbackService callbacks) { this.callbacks = callbacks; }

    @RabbitListener(queues = RabbitConfig.BOT_CALLBACK_ANSWERS_QUEUE)
    public void onAnswer(AnswerMessage m) {
        callbacks.complete(m.callbackId(), new BotCallbackService.Answer(m.text(), m.showAlert(), m.url()));
    }
}
