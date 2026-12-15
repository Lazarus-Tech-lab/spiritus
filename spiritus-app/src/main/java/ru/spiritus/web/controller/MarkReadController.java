package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;

import java.util.UUID;

/** POST /api/chats/{chatId}/read из MessageController по схеме. */
@RestController
@RequestMapping("/api/chats/{chatId}/read")
@Tag(name = "Messages")
@SecurityRequirement(name = "bearerAuth")
public class MarkReadController {
    private final MessageService messageService;

    public MarkReadController(MessageService messageService) {
        this.messageService = messageService;
    }

    @PostMapping
    @Operation(summary = "Отметить чат прочитанным до момента")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal AuthenticatedUser principal,
                                         @PathVariable UUID chatId,
                                         @RequestBody(required = false) MessageWebDtos.MarkReadRequest request) {
        messageService.markRead(principal.userId(), chatId, request == null ? null : request.upTo());
        return ResponseEntity.noContent().build();
    }
}
