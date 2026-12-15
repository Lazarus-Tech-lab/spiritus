package ru.spiritus.notification.service;

import org.springframework.stereotype.Service;
import ru.spiritus.notification.messaging.ChatEventMessage;
import ru.spiritus.notification.port.out.ChatParticipantReader;

import java.util.Set;
import java.util.UUID;

/**
 * Рассылка лёгких событий чата по SSE (#4). В БД ничего не пишет: офлайн-клиент получит актуальное
 * состояние при следующей загрузке чата. «Печатает…» не уходит самому автору, остальные события —
 * всем участникам, включая автора (его другие устройства обновят ленту и счётчик непрочитанных).
 */
@Service
public class ChatEventService {
    static final Set<String> KNOWN_TYPES = Set.of(
            "message.updated", "message.deleted", "message.reactions", "chat.read", ChatEventMessage.CHAT_TYPING);

    private final ChatParticipantReader participantReader;
    private final EventStreamService eventStreamService;

    public ChatEventService(ChatParticipantReader participantReader, EventStreamService eventStreamService) {
        this.participantReader = participantReader;
        this.eventStreamService = eventStreamService;
    }

    /** @return сколько получателей было онлайн-кандидатами (для тестов и логов). */
    public int dispatch(ChatEventMessage event) {
        if (event == null || event.chatId() == null || event.actorId() == null || !KNOWN_TYPES.contains(event.type())) {
            throw new IllegalArgumentException("chat event is incomplete or unknown");
        }
        boolean typing = ChatEventMessage.CHAT_TYPING.equals(event.type());
        int sent = 0;
        for (UUID userId : participantReader.findUserIdsByChatId(event.chatId())) {
            if (typing && userId.equals(event.actorId())) continue;
            if (!eventStreamService.isOnline(userId)) continue;
            eventStreamService.publish(userId, event.type(), event);
            sent++;
        }
        return sent;
    }
}
