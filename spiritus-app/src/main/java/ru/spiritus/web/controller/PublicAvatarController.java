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
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.ContactOverrideService contacts;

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

    @GetMapping("/avatars/{userId}/photos/{photoId}")
    @Operation(summary = "#331: фото профиля по id (текущее или из истории; без авторизации, id не угадывается)")
    public ResponseEntity<InputStreamResource> photo(@PathVariable UUID userId, @PathVariable UUID photoId) {
        var avatar = userService.getPublicPhoto(userId, photoId);
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePublic().immutable())
                .contentType(MediaType.parseMediaType(avatar.contentType()))
                .body(new InputStreamResource(avatar.input()));
    }

    @GetMapping("/contact-avatars/{overrideId}/{photoId}")
    @Operation(summary = "#333: своё фото контакта (видно владельцу; ссылка не угадывается)")
    public ResponseEntity<InputStreamResource> contactAvatar(@PathVariable UUID overrideId, @PathVariable UUID photoId) {
        var avatar = contacts.getAvatar(overrideId, photoId);
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePrivate().immutable())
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
