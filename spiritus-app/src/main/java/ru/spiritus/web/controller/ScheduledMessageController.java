package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.ScheduledMessageService;
import ru.spiritus.domain.ScheduledMessage;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;

import java.util.List;
import java.util.UUID;

/** #26 (B13): отложенные сообщения. */
@RestController
@RequestMapping("/api/chats/{chatId}/scheduled-messages")
@Tag(name = "ScheduledMessages")
@SecurityRequirement(name = "bearerAuth")
public class ScheduledMessageController {
    private final ScheduledMessageService service;

    public ScheduledMessageController(ScheduledMessageService service) { this.service = service; }

    @PostMapping
    @Operation(summary = "Отложить текстовое сообщение на sendAt (до 365 дней вперёд; в SECRET-чатах нельзя)")
    public ResponseEntity<MessageWebDtos.ScheduledMessageResponse> create(@AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID chatId, @Valid @RequestBody MessageWebDtos.ScheduledMessageRequest r) {
        var m = service.create(principal.userId(), chatId, r.body(), r.sendAt(), r.replyToMessageId(), r.topicId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(m));
    }

    @GetMapping
    @Operation(summary = "Мои ожидающие отправки сообщения в чате (по sendAt)")
    public List<MessageWebDtos.ScheduledMessageResponse> list(@AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID chatId) {
        return service.list(principal.userId(), chatId).stream().map(ScheduledMessageController::toResponse).toList();
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Изменить текст и/или время (только PENDING; иначе 409)")
    public MessageWebDtos.ScheduledMessageResponse update(@AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID chatId, @PathVariable UUID id, @RequestBody MessageWebDtos.ScheduledMessageUpdateRequest r) {
        return toResponse(service.update(principal.userId(), chatId, id, r.body(), r.sendAt()));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Отменить отложенное сообщение (только PENDING; иначе 409)")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID chatId, @PathVariable UUID id) {
        service.cancel(principal.userId(), chatId, id);
        return ResponseEntity.noContent().build();
    }

    private static MessageWebDtos.ScheduledMessageResponse toResponse(ScheduledMessage m) {
        return new MessageWebDtos.ScheduledMessageResponse(m.getId(), m.getChatId(), m.getBody(), m.getReplyToMessageId(), m.getTopicId(),
                m.getSendAt(), m.getStatus().name(), m.getMessageId(), m.getCreatedAt());
    }
}
