package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import java.util.UUID;

/** POST /api/chats/{chatId}/typing — «печатает…» (#4): ничего не хранит, рассылается участникам по SSE как chat.typing. */
@RestController
@RequestMapping("/api/chats/{chatId}/typing")
@Tag(name = "Messages")
@SecurityRequirement(name = "bearerAuth")
public class TypingController {
    private final MessageService messageService;

    public TypingController(MessageService messageService) {
        this.messageService = messageService;
    }

    @PostMapping
    @Operation(summary = "Сообщить, что пользователь печатает (клиент шлёт не чаще раза в 4 с)")
    public ResponseEntity<Void> typing(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        messageService.typing(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }
}
