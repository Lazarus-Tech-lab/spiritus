package ru.spiritus.notification.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import ru.spiritus.notification.security.AuthenticatedUser;
import ru.spiritus.notification.service.EventStreamService;
import ru.spiritus.notification.service.NotificationService;
import ru.spiritus.notification.web.dto.NotificationResponse;

import java.util.Map;

/** EventController (SSE): подписка только на события текущего пользователя. Живёт в notification-процессе. */
@RestController
@RequestMapping("/api/events")
@Tag(name = "Events (SSE)")
@SecurityRequirement(name = "bearerAuth")
public class EventController {
    private static final Logger log = LoggerFactory.getLogger(EventController.class);

    private final EventStreamService eventStreamService;
    private final NotificationService notificationService;

    public EventController(EventStreamService eventStreamService, NotificationService notificationService) {
        this.eventStreamService = eventStreamService;
        this.notificationService = notificationService;
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Подписка SSE: message.created / notification.created")
    public ResponseEntity<SseEmitter> stream(@AuthenticationPrincipal AuthenticatedUser principal,
                                             @RequestParam(name = "snapshot", defaultValue = "0") String snapshot) {
        boolean batch = "1".equals(snapshot) || "true".equalsIgnoreCase(snapshot);
        SseEmitter emitter = eventStreamService.subscribe(principal.userId(), principal.sessionId());
        eventStreamService.sendToEmitter(emitter, "connected", Map.of("userId", principal.userId().toString()));
        // Сразу отправить снимок непрочитанных; офлайн-получатели получают их при следующем заходе.
        try {
            var unread = notificationService.listUnread(principal.userId());
            var mentionedIds = notificationService.mentionedMessageIds(unread, principal.userId());
            if (batch) {
                // Один массив вместо до 100 отдельных событий (#576); пустой снапшот не шлём.
                if (!unread.isEmpty()) {
                    var items = unread.stream()
                            .map(n -> NotificationResponse.from(n, mentionedIds.contains(n.getMessageId())))
                            .toList();
                    eventStreamService.sendToEmitter(emitter, "notification.snapshot", items);
                }
            } else {
                unread.forEach(notification ->
                        eventStreamService.sendToEmitter(emitter, "notification.created",
                                NotificationResponse.from(notification, mentionedIds.contains(notification.getMessageId()))));
            }
        } catch (RuntimeException e) {
            log.warn("failed to send unread snapshot for user {}: {}", principal.userId(), e.getMessage());
        }
        return ResponseEntity.ok()
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }
}
