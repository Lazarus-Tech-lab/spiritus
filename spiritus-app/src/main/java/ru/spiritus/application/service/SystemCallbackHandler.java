package ru.spiritus.application.service;

import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;

import java.util.UUID;

/**
 * #690: обработчик нажатий кнопок в сообщениях SYSTEM-аккаунта (выполняется в app, без Rabbit).
 * Реализации регистрируются как Spring-бины; первый, у кого {@link #supports} вернул true, получает нажатие.
 */
public interface SystemCallbackHandler {
    boolean supports(User systemUser, Message message);

    /** #691: currentSessionId — сессия нажавшего (из JWT), может быть null. Возвращает ответ; null — ничего показывать не нужно. */
    BotCallbackService.Answer handle(UUID fromUserId, User systemUser, Message message, String data,
                                     UUID currentSessionId);
}
