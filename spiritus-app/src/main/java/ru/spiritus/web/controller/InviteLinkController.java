package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ru.spiritus.application.service.InviteLinkService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.ChatWebDtos;
import ru.spiritus.web.dto.InviteLinkDtos.CreateInviteLinkRequest;
import ru.spiritus.web.dto.InviteLinkDtos.InviteLinkPreview;
import ru.spiritus.web.dto.InviteLinkDtos.InviteLinkResponse;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.UUID;

/** #30: ссылки-приглашения в группы и каналы. */
@RestController
@Tag(name = "InviteLinks")
@SecurityRequirement(name = "bearerAuth")
public class InviteLinkController {
    private final InviteLinkService service;
    private final ApiMapper mapper;

    public InviteLinkController(InviteLinkService service, ApiMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @PostMapping("/api/chats/{chatId}/invite-links")
    @Operation(summary = "Создать ссылку-приглашение (OWNER группы/канала)")
    public ResponseEntity<InviteLinkResponse> create(@AuthenticationPrincipal AuthenticatedUser principal,
                                                     @PathVariable UUID chatId,
                                                     @RequestBody(required = false) CreateInviteLinkRequest request) {
        var link = service.create(principal.userId(), chatId,
                request == null ? null : request.expiresAt(), request == null ? null : request.usageLimit());
        return ResponseEntity.status(HttpStatus.CREATED).body(InviteLinkResponse.of(link));
    }

    @GetMapping("/api/chats/{chatId}/invite-links")
    @Operation(summary = "Ссылки-приглашения чата (OWNER)")
    public List<InviteLinkResponse> list(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        return service.list(principal.userId(), chatId).stream().map(InviteLinkResponse::of).toList();
    }

    @DeleteMapping("/api/chats/{chatId}/invite-links/{id}")
    @Operation(summary = "Отозвать ссылку-приглашение (OWNER)")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal AuthenticatedUser principal,
                                       @PathVariable UUID chatId, @PathVariable UUID id) {
        service.revoke(principal.userId(), chatId, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/invite-links/{token}")
    @Operation(summary = "Превью чата по токену ссылки-приглашения")
    public InviteLinkPreview preview(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable String token) {
        var p = service.preview(principal.userId(), token);
        return new InviteLinkPreview(p.chat().getId(), p.chat().getType(), p.chat().getTitle(),
                mapper.chatAvatarUrl(p.chat()), p.participantsCount(), p.alreadyMember());
    }

    @PostMapping("/api/invite-links/{token}/join")
    @Operation(summary = "Вступить в группу/канал по ссылке-приглашению")
    public ChatWebDtos.ChatResponse join(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable String token) {
        return mapper.toChatResponse(service.join(principal.userId(), token));
    }
}
