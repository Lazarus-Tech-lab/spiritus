package ru.spiritus.notification.port.out;

import java.util.UUID;

/** Порт: отправка push-.ping на endpoint UnifiedPush-дистрибьютора (#11). Реализация — push/HttpPushSender. */
public interface PushSender {
    void send(String endpointUrl, UUID chatId, UUID messageId);
}