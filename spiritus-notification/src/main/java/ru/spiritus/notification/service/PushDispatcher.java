package ru.spiritus.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.spiritus.notification.persistence.JpaPushRegistrationRepository;
import ru.spiritus.notification.port.out.PushSender;

import java.util.UUID;

/** PushDispatcher (#11): разослать push-.ping всем endpoint'ам пользователя. Ошибки глотает — SSE-путь не зависит от пуша. */
@Service
public class PushDispatcher {
    private static final Logger log = LoggerFactory.getLogger(PushDispatcher.class);

    private final JpaPushRegistrationRepository registrations;
    private final PushSender sender;

    public PushDispatcher(JpaPushRegistrationRepository registrations, PushSender sender) {
        this.registrations = registrations;
        this.sender = sender;
    }

    public void sendToUser(UUID userId, UUID chatId, UUID messageId) {
        try {
            registrations.findByUserIdOrderByCreatedAtAsc(userId)
                    .forEach(reg -> sender.send(reg.getEndpoint(), chatId, messageId));
        } catch (RuntimeException e) {
            log.warn("push dispatch for user {} failed: {}", userId, e.toString());
        }
    }
}