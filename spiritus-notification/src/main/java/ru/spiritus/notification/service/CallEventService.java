package ru.spiritus.notification.service;

import org.springframework.stereotype.Service;
import ru.spiritus.notification.messaging.CallEventMessage;

import java.util.Set;

/**
 * #465: рассылка событий звонка по SSE. Адресатов (пользователь + опционально конкретная сессия) вычисляет
 * основное приложение; здесь только доставка: sessionId=null — все устройства пользователя, иначе одно устройство.
 * Звонок — отдельный канал: ни БД, ни уведомлений, офлайн-адресат просто не получает (актуальное состояние — GET /api/calls/active).
 */
@Service
public class CallEventService {
    static final Set<String> KNOWN_TYPES = Set.of(
            CallEventMessage.INCOMING, CallEventMessage.ACCEPTED, CallEventMessage.ENDED, CallEventMessage.SIGNAL);

    private final EventStreamService eventStreamService;

    public CallEventService(EventStreamService eventStreamService) { this.eventStreamService = eventStreamService; }

    /** @return сколько адресатов получило событие (онлайн-кандидаты). */
    public int dispatch(CallEventMessage event) {
        if (event == null || event.callId() == null || event.targets() == null || !KNOWN_TYPES.contains(event.type())) {
            throw new IllegalArgumentException("call event is incomplete or unknown");
        }
        if (!eventStreamService.hasSubscribers()) return 0;
        CallEventMessage payload = event.withoutTargets();
        int sent = 0;
        for (CallEventMessage.Target t : event.targets()) {
            if (t == null || t.userId() == null) continue;
            if (t.sessionId() == null) {
                if (!eventStreamService.isOnline(t.userId())) continue;
                eventStreamService.publish(t.userId(), event.type(), payload);
                sent++;
            } else if (eventStreamService.publishToSession(t.userId(), t.sessionId(), event.type(), payload)) {
                sent++;
            }
        }
        return sent;
    }
}
