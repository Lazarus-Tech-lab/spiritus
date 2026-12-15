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
import ru.spiritus.application.service.UserService;

import java.util.UUID;

/** Публичная отдача аватарки: GET /api/public/avatars/{userId} (permitAll, 404 если аватарки нет). */
@RestController
@RequestMapping("/api/public")
@Tag(name = "Users")
public class PublicAvatarController {
    private final UserService userService;

    public PublicAvatarController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/avatars/{userId}")
    @Operation(summary = "Публичная отдача текущей аватарки (без авторизации)")
    public ResponseEntity<InputStreamResource> avatar(@PathVariable UUID userId) {
        var avatar = userService.getPublicAvatar(userId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.contentType()))
                .body(new InputStreamResource(avatar.input()));
    }
}
