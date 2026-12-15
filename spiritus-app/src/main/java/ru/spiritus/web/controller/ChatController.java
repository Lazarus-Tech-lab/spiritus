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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.ChatWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.UUID;

@RestController
@RequestMapping("/api/chats")
@Tag(name = "Chats")
@SecurityRequirement(name = "bearerAuth")
public class ChatController {
    private final ChatService chatService;
    private final UserService userService;
    private final ApiMapper mapper;

    public ChatController(ChatService chatService, UserService userService, ApiMapper mapper) {
        this.chatService = chatService;
        this.userService = userService;
        this.mapper = mapper;
    }

    @PostMapping
    @Operation(summary = "Создать чат: DIRECT (идемпотентно по паре), GROUP или CHANNEL (с ролями участников); SELF создаётся сам при регистрации")
    public ResponseEntity<ChatWebDtos.ChatResponse> create(@AuthenticationPrincipal AuthenticatedUser principal,
                                                           @Valid @RequestBody ChatWebDtos.CreateChatRequest request) {
        var view = chatService.createChat(principal.userId(), request.type(), request.title(), request.allowComments(),
                request.participantIds(), request.posterIds(), request.subscriberIds());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toChatResponse(view));
    }

    @GetMapping
    @Operation(summary = "Мои чаты, включая SELF и CHANNEL (курсорная пагинация; в ответе своя папка и роль)")
    public ChatWebDtos.ChatPageResponse list(@AuthenticationPrincipal AuthenticatedUser principal,
                                             @RequestParam(required = false) String cursor,
                                             @RequestParam(defaultValue = "50") int limit) {
        var page = chatService.listMyChats(principal.userId(), cursor, limit);
        return new ChatWebDtos.ChatPageResponse(
                page.items().stream().map(mapper::toChatResponse).toList(), page.nextCursor());
    }

    @GetMapping("/{chatId}")
    @Operation(summary = "Чат и участники (аватарка, статус, online; для канала — роли и allowComments)")
    public ChatWebDtos.ChatResponse get(@AuthenticationPrincipal AuthenticatedUser principal,
                                        @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatService.getChat(principal.userId(), chatId));
    }

    @PostMapping("/{chatId}/participants")
    @Operation(summary = "Добавить участника в беседу/канал (для канала — с ролью SUBSCRIBER/POSTER/ADMIN)")
    public ChatWebDtos.ChatResponse addParticipant(@AuthenticationPrincipal AuthenticatedUser principal,
                                                   @PathVariable UUID chatId,
                                                   @Valid @RequestBody ChatWebDtos.AddParticipantRequest request) {
        return mapper.toChatResponse(chatService.addParticipant(principal.userId(), chatId, request.userId(), request.role()));
    }

    @PatchMapping("/{chatId}/participants/{userId}")
    @Operation(summary = "Сменить роль участника (канал: OWNER/ADMIN/POSTER/SUBSCRIBER; группа: OWNER/MEMBER)")
    public ChatWebDtos.ChatResponse setParticipantRole(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID chatId,
                                                       @PathVariable UUID userId,
                                                       @Valid @RequestBody ChatWebDtos.SetParticipantRoleRequest request) {
        return mapper.toChatResponse(chatService.setParticipantRole(principal.userId(), chatId, userId, request.role()));
    }

    @DeleteMapping("/{chatId}/participants/{userId}")
    @Operation(summary = "Удалить участника из беседы/канала")
    public ResponseEntity<Void> removeParticipant(@AuthenticationPrincipal AuthenticatedUser principal,
                                                  @PathVariable UUID chatId,
                                                  @PathVariable UUID userId) {
        chatService.removeParticipant(principal.userId(), chatId, userId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{chatId}/settings")
    @Operation(summary = "Настройки канала: allowComments (только OWNER)")
    public ChatWebDtos.ChatResponse updateSettings(@AuthenticationPrincipal AuthenticatedUser principal,
                                                   @PathVariable UUID chatId,
                                                   @Valid @RequestBody ChatWebDtos.ChannelSettingsRequest request) {
        return mapper.toChatResponse(chatService.updateChannelSettings(principal.userId(), chatId, request.allowComments()));
    }

    @PatchMapping("/{chatId}/folder")
    @Operation(summary = "Поместить чат в папку текущего пользователя (folderId или null)")
    public ChatWebDtos.ChatResponse assignFolder(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId,
                                                 @RequestBody ChatWebDtos.AssignChatFolderRequest request) {
        userService.assignChatToFolder(principal.userId(), chatId, request == null ? null : request.folderId());
        return mapper.toChatResponse(chatService.getChat(principal.userId(), chatId));
    }
}
