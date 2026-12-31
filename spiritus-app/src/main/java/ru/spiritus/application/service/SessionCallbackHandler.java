package ru.spiritus.application.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.event.SessionRevoked;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.UserSessionRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserSession;

import java.util.UUID;

/** #691: кнопки «Это я» / «Завершить этот сеанс» в уведомлении о новом входе (callback_data {@code ok:<sid>} / {@code revoke:<sid>}). */
@Component
public class SessionCallbackHandler implements SystemCallbackHandler {
    private final UserSessionRepository sessions;
    private final AuthService authService;
    private final MessageService messageService;
    private final ApplicationEventPublisher events;

    public SessionCallbackHandler(UserSessionRepository sessions, AuthService authService,
                                  MessageService messageService, ApplicationEventPublisher events) {
        this.sessions = sessions;
        this.authService = authService;
        this.messageService = messageService;
        this.events = events;
    }

    @Override
    public boolean supports(User systemUser, Message message) {
        String m = message.getReplyMarkup();
        // #694: только сообщения @spiritus — кнопки других системных аккаунтов (bf:…) сюда не попадают
        return SystemAccount.ID.equals(systemUser.getId()) && m != null && (m.contains("\"ok:") || m.contains("\"revoke:"));
    }

    @Override
    @Transactional
    public BotCallbackService.Answer handle(UUID fromUserId, User systemUser, Message message, String data,
                                            UUID currentSessionId) {
        boolean revoke = data.startsWith("revoke:");
        if (!revoke && !data.startsWith("ok:")) return BotCallbackService.Answer.EMPTY;
        UUID sid;
        try {
            sid = UUID.fromString(data.substring(data.indexOf(':') + 1));
        } catch (IllegalArgumentException e) {
            return BotCallbackService.Answer.EMPTY;
        }
        UserSession session = sessions.findById(sid).orElseThrow(() -> ApiException.notFound("session"));
        if (!session.getUserId().equals(fromUserId)) throw ApiException.notFound("session");
        String base = message.getBody() == null ? "" : message.getBody();
        if (revoke && sid.equals(currentSessionId)) {
            return new BotCallbackService.Answer("Это текущий сеанс", true, null);
        }
        if (session.isRevoked()) {
            messageService.editSystemMessage(message.getChatId(), message.getId(), base + "\n\nСеанс уже завершён", null);
            return new BotCallbackService.Answer("Сеанс уже завершён", true, null);
        }
        if (revoke) {
            authService.revokeSession(fromUserId, sid);
            events.publishEvent(new SessionRevoked(sid));
            messageService.editSystemMessage(message.getChatId(), message.getId(), base + "\n\nСеанс завершён", null);
            return new BotCallbackService.Answer("Сеанс завершён", false, null);
        }
        messageService.editSystemMessage(message.getChatId(), message.getId(), base + "\n\nВы подтвердили этот вход", null);
        return BotCallbackService.Answer.EMPTY;
    }
}
