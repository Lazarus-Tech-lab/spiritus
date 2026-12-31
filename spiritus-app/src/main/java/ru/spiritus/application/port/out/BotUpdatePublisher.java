package ru.spiritus.application.port.out;

import java.time.Instant;
import java.util.UUID;

/** #690: доставка обновлений боту (RabbitMQ, ключ {@code bot.update.<type>}); сбой брокера не должен ронять запрос. */
public interface BotUpdatePublisher {
    /** Нажатие inline-кнопки. chatSeq — номер сообщения в чате (для Bot API message_id). */
    record CallbackQuery(UUID callbackId, UUID botUserId, UUID fromUserId, UUID chatId, UUID messageId,
                         long chatSeq, String data, Instant createdAt) {}

    void publishCallbackQuery(CallbackQuery update);
}
