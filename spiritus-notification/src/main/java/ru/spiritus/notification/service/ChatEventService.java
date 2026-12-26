package ru.spiritus.notification.service;

import org.springframework.stereotype.Service;
import ru.spiritus.notification.messaging.ChatEventMessage;
import ru.spiritus.notification.port.out.ChatParticipantReader;

import java.util.Set;
import java.util.UUID;

/**
 * Рассылка лёгких событий по SSE (#4, #48). В БД ничего не пишет: офлайн-клиент получит актуальное
 * состояние при следующей загрузке чата. Адресаты по типам:
 * <ul>
 *   <li>«печатает…» — всем участникам, кроме автора;</li>
 *   <li>{@code message.created} — только автору: получатели уже узнали через notification.created
 *       (с записью в БД и системным уведомлением), а другие устройства автора иначе не обновят ленту/список;</li>
 *   <li>{@code user.updated} — самому пользователю и всем его собеседникам по общим чатам;</li>
 *   <li>chat.updated с recipientIds (#605) — участникам и явным получателям;</li>
 *   <li>остальные события чата — всем участникам, включая автора (его другие устройства обновят ленту и счётчик непрочитанных).</li>
 * </ul>
 */
@Service
public class ChatEventService {
    static final Set<String> KNOWN_TYPES = Set.of(
            "message.created", "message.updated", "message.deleted", "message.reactions",
            "chat.read", ChatEventMessage.CHAT_TYPING, ChatEventMessage.CHAT_UPDATED,
            ChatEventMessage.USER_UPDATED, "chat.topics");

    private final ChatParticipantReader participantReader;
    private final EventStreamService eventStreamService;

    public ChatEventService(ChatParticipantReader participantReader, EventStreamService eventStreamService) {
        this.participantReader = participantReader;
        this.eventStreamService = eventStreamService;
    }

    /** @return сколько получателей было онлайн-кандидатами (для тестов и логов). */
    public int dispatch(ChatEventMessage event) {
        if (event == null || event.actorId() == null || !KNOWN_TYPES.contains(event.type())) {
            throw new IllegalArgumentException("chat event is incomplete or unknown");
        }
        int sent = 0;
        // #313: никого не слушает — участников из БД не читаем
        if (!eventStreamService.hasSubscribers()) return 0;
        if (ChatEventMessage.USER_UPDATED.equals(event.type())) {
            for (UUID userId : participantReader.findCoParticipantUserIds(event.actorId())) {
                if (!eventStreamService.isOnline(userId)) continue;
                eventStreamService.publish(userId, event.type(), event);
                sent++;
            }
            return sent;
        }
        if (event.chatId() == null) {
            throw new IllegalArgumentException("chat event is incomplete or unknown");
        }
        if (ChatEventMessage.MESSAGE_CREATED.equals(event.type())) {
            if (eventStreamService.isOnline(event.actorId())) {
                eventStreamService.publish(event.actorId(), event.type(), event);
                sent++;
            }
            return sent;
        }
        boolean typing = ChatEventMessage.CHAT_TYPING.equals(event.type());
        // #605: участники из БД ∪ явные получатели (чат удалён / пользователь вышел — в БД их уже нет)
        java.util.Set<UUID> recipients = new java.util.LinkedHashSet<>(participantReader.findUserIdsByChatId(event.chatId()));
        boolean explicit = event.recipientIds() != null && !event.recipientIds().isEmpty();
        if (explicit) recipients.addAll(event.recipientIds());
        ChatEventMessage payload = explicit ? event.withoutRecipients() : event;
        for (UUID userId : recipients) {
            if (typing && userId.equals(event.actorId())) continue;
            if (!eventStreamService.isOnline(userId)) continue;
            eventStreamService.publish(userId, event.type(), payload);
            sent++;
        }
        return sent;
    }
}
