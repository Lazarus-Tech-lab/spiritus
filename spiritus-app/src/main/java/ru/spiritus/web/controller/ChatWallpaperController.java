package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ru.spiritus.application.service.ChatWallpaperService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;

import java.util.Map;
import java.util.UUID;

/** #405: фон канала/группы от администратора и отключение его участником. */
@RestController
@RequestMapping("/api/chats/{chatId}/wallpaper")
public class ChatWallpaperController {
    public record WallpaperRequest(String spec) {}
    public record HiddenRequest(boolean hidden) {}

    private final ChatWallpaperService service;

    public ChatWallpaperController(ChatWallpaperService service) {
        this.service = service;
    }

    @PutMapping
    @Operation(summary = "Задать фон чата для всех участников (OWNER/ADMIN канала или группы)")
    public Map<String, Object> set(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                   @RequestBody WallpaperRequest request) {
        var w = service.set(principal.userId(), chatId, request == null ? null : request.spec());
        return Map.of("chatId", w.chatId(), "spec", w.spec(), "updatedAt", w.updatedAt());
    }

    @DeleteMapping
    @Operation(summary = "Убрать фон чата (OWNER/ADMIN)")
    public ResponseEntity<Void> reset(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        service.reset(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/hidden")
    @Operation(summary = "Отключить (hidden=true) или вернуть фон чата у себя")
    public ResponseEntity<Void> hidden(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                       @RequestBody HiddenRequest request) {
        service.setHidden(principal.userId(), chatId, request != null && request.hidden());
        return ResponseEntity.noContent().build();
    }
}
