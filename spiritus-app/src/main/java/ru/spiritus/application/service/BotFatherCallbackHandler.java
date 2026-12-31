package ru.spiritus.application.service;

import org.springframework.stereotype.Component;
import ru.spiritus.domain.BotFather;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;

import java.util.UUID;

/** #694: кнопки сообщений @botfather ({@code bf:<action>:<botNum>}). */
@Component
public class BotFatherCallbackHandler implements SystemCallbackHandler {
    private final BotFatherService service;

    public BotFatherCallbackHandler(BotFatherService service) {
        this.service = service;
    }

    @Override
    public boolean supports(User systemUser, Message message) {
        return BotFather.ID.equals(systemUser.getId());
    }

    @Override
    public BotCallbackService.Answer handle(UUID fromUserId, User systemUser, Message message, String data,
                                            UUID currentSessionId) {
        return service.onCallback(fromUserId, message, data);
    }
}
