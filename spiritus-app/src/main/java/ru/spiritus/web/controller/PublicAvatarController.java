package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.UserService;

import java.util.UUID;

/** Публичная отдача аватарок: /api/public/avatars/{userId} и /api/public/chats/{id}/avatar (permitAll, 404 если нет). */
@RestController
@RequestMapping("/api/public")
@Tag(name = "Users")
public class PublicAvatarController {
    private final UserService userService;
    private final ChatService chatService;

    public PublicAvatarController(UserService userService, ChatService chatService) {
        this.userService = userService;
        this.chatService = chatService;
    }

    @GetMapping("/avatars/{userId}")
    @Operation(summary = "Публичная отдача текущей аватарки (без авторизации)")
    public ResponseEntity<InputStreamResource> avatar(@PathVariable UUID userId) {
        var avatar = userService.getPublicAvatar(userId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.contentType()))
                .body(new InputStreamResource(avatar.input()));
    }

    @GetMapping("/chats/{chatId}/avatar")
    @Operation(summary = "Публичная отдача аватарки чата (GROUP/CHANNEL, без авторизации)")
    public ResponseEntity<InputStreamResource> chatAvatar(@PathVariable UUID chatId) {
        var avatar = chatService.getPublicChatAvatar(chatId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.contentType()))
                .body(new InputStreamResource(avatar.input()));
    }
}
