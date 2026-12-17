package ru.spiritus.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.notification.domain.Notification;
import ru.spiritus.notification.messaging.MessageCreatedEvent;
import ru.spiritus.notification.port.out.ChatParticipantReader;
import ru.spiritus.notification.port.out.MentionReader;
import ru.spiritus.notification.port.out.NotificationRepository;
import ru.spiritus.notification.web.dto.NotificationResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** NotificationService (отдельный процесс): onMessageCreated / dispatch. */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final ChatParticipantReader participantReader;
    private final EventStreamService eventStreamService;
    private final MentionReader mentionReader;
    private final PushDispatcher pushDispatcher;

    public NotificationService(NotificationRepository notificationRepository,
                               ChatParticipantReader participantReader,
                               EventStreamService eventStreamService,
                               MentionReader mentionReader,
                               PushDispatcher pushDispatcher) {
        this.notificationRepository = notificationRepository;
        this.participantReader = participantReader;
        this.eventStreamService = eventStreamService;
        this.mentionReader = mentionReader;
        this.pushDispatcher = pushDispatcher;
    }

    /** Получатели: участники чата минус senderId; Notification(isRead=false) на каждого. Идемпотентно по (messageId+recipientId). */
    @Transactional
    public List<Notification> onMessageCreated(MessageCreatedEvent event) {
        if (event == null || event.id() == null || event.chatId() == null || event.senderId() == null) {
            throw new IllegalArgumentException("message.created event is incomplete");
        }
        List<UUID> recipients = participantReader.findUserIdsByChatId(event.chatId()).stream()
                .filter(id -> !id.equals(event.senderId()))
                .toList();
        List<Notification> created = new ArrayList<>();
        for (UUID recipientId : recipients) {
            if (notificationRepository.existsByMessageIdAndRecipientId(event.id(), recipientId)) {
                continue;
            }
            Notification notification = Notification.create(recipientId, event.chatId(), event.id());
            try {
                created.add(notificationRepository.save(notification));
            } catch (DataIntegrityViolationException e) {
                log.debug("duplicate notification skipped for message {} recipient {}", event.id(), recipientId);
            }
        }
        java.util.Map<UUID, Instant> mutedByUser = participantReader.mutedUntilByUserId(event.chatId());
        created.forEach(n -> dispatch(n, mutedByUser));
        return created;
    }

    /** Опубликовать notification в SSE для онлайн-получателей; офлайн получат снимок непрочитанных при подписке. */
    public void dispatch(Notification notification) {
        dispatch(notification, java.util.Map.of());
    }

    /** SSE + push-.ping всем endpoint'ам дистрибьюторов получателя (#11); mute подавляет только пуш, SSE не трогаем. */
    private void dispatch(Notification notification, java.util.Map<UUID, Instant> mutedByUser) {
        boolean mentioned = mentionReader.isMentioned(notification.getMessageId(), notification.getRecipientId());
        Instant mutedUntil = mutedByUser.get(notification.getRecipientId());
        boolean muted = mutedUntil != null && mutedUntil.isAfter(Instant.now());
        eventStreamService.publish(notification.getRecipientId(), "notification.created",
                NotificationResponse.from(notification, mentioned, muted));
        if (!muted && notification.getChatId() != null && notification.getMessageId() != null) {
            pushDispatcher.sendToUser(notification.getRecipientId(), notification.getChatId(), notification.getMessageId());
        }
    }

    /** #25: упомянут ли получатель в уведомлении (для SSE-снапшота в EventController). */
    public boolean isMentioned(Notification notification) {
        return mentionReader.isMentioned(notification.getMessageId(), notification.getRecipientId());
    }

    /** #25: пакетный вариант для снапшота — id упомянувших сообщений пользователя. */
    public java.util.Set<UUID> mentionedMessageIds(java.util.Collection<Notification> notifications, UUID userId) {
        java.util.List<UUID> ids = notifications.stream().map(Notification::getMessageId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        return mentionReader.mentionedMessageIds(userId, ids);
    }

    /** Окно и размер SSE-снапшота непрочитанных: раньше отдавалась вся история при каждом переподключении. */
    static final Duration SNAPSHOT_WINDOW = Duration.ofDays(7);
    static final int SNAPSHOT_LIMIT = 100;

    @Transactional(readOnly = true)
    public List<Notification> listUnread(UUID userId) {
        return notificationRepository.findRecentUnreadByRecipientId(
                userId, Instant.now().minus(SNAPSHOT_WINDOW), SNAPSHOT_LIMIT);
    }
}
