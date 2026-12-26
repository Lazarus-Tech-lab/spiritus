package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.ChatWebDtos;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/chats")
@Tag(name = "Chats")
@SecurityRequirement(name = "bearerAuth")
public class ChatController {
    private final ChatService chatService;
    private final UserService userService;
    private final ApiMapper mapper;
    private final ru.spiritus.application.service.ChatInviteService chatInviteService;

    public ChatController(ChatService chatService, UserService userService, ApiMapper mapper,
                          ru.spiritus.application.service.ChatInviteService chatInviteService) {
        this.chatInviteService = chatInviteService;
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
        return new ChatWebDtos.ChatPageResponse(mapper.toChatResponses(page.items()), page.nextCursor());
    }

    @GetMapping("/{chatId}")
    @Operation(summary = "Чат и участники (аватарка, статус, online; для канала — роли и allowComments)")
    public ChatWebDtos.ChatResponse get(@AuthenticationPrincipal AuthenticatedUser principal,
                                        @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatService.getChat(principal.userId(), chatId));
    }

    @PostMapping("/{chatId}/participants")
    @Operation(summary = "Пригласить в группу/канал (#53, #572): участник не создаётся, в личку уходит адресная карточка-приглашение (MessageResponse.invite); роль канала ADMIN/SUBSCRIBER")
    public ChatWebDtos.ChatResponse addParticipant(@AuthenticationPrincipal AuthenticatedUser principal,
                                                   @PathVariable UUID chatId,
                                                   @Valid @RequestBody ChatWebDtos.AddParticipantRequest request) {
        return mapper.toChatResponse(chatService.addParticipant(principal.userId(), chatId, request.userId(), request.role()));
    }

    @PostMapping("/{chatId}/invite/accept")
    @Operation(summary = "#572: принять адресное приглашение (только адресат; 404 — нет приглашения, 410 — отклонено/истекло)")
    public ChatWebDtos.ChatResponse acceptInvite(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatInviteService.accept(principal.userId(), chatId));
    }

    @PostMapping("/{chatId}/invite/decline")
    @Operation(summary = "#572: отклонить адресное приглашение (только адресат; 404 — нет приглашения, 409 — уже принято)")
    public ResponseEntity<Void> declineInvite(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @PathVariable UUID chatId) {
        chatInviteService.decline(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{chatId}/participants/{userId}")
    @Operation(summary = "Сменить роль участника (канал: OWNER/ADMIN/SUBSCRIBER; группа: OWNER/MEMBER)")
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

    // ---- #82: описание и аватарка групповых чатов и каналов ----

    @PatchMapping("/{chatId}/profile")
    @Operation(summary = "Описание чата (GROUP/CHANNEL; OWNER/ADMIN; пустая строка очищает)")
    public ChatWebDtos.ChatResponse updateProfile(@AuthenticationPrincipal AuthenticatedUser principal,
                                                  @PathVariable UUID chatId,
                                                  @Valid @RequestBody ChatWebDtos.ChatProfileRequest request) {
        return mapper.toChatResponse(chatService.updateChatProfile(principal.userId(), chatId,
                request == null ? null : request.description()));
    }

    @PostMapping(value = "/{chatId}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Аватарка чата (GROUP/CHANNEL; OWNER/ADMIN; multipart; JPEG/PNG/WebP; до 10 МБ)")
    public ChatWebDtos.ChatResponse setAvatar(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @PathVariable UUID chatId,
                                              @RequestParam("file") MultipartFile file) {
        try {
            return mapper.toChatResponse(chatService.setChatAvatar(principal.userId(), chatId,
                    file.getContentType(), file.getSize(), file.getInputStream()));
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
    }

    @DeleteMapping("/{chatId}/avatar")
    @Operation(summary = "Удалить аватарку чата")
    public ChatWebDtos.ChatResponse deleteAvatar(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatService.deleteChatAvatar(principal.userId(), chatId));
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

    // ---- #7/#85: настройки чата на пользователя, закрепление, очистка истории ----

    @PatchMapping("/{chatId}/notifications")
    @Operation(summary = "Уведомления чата: muted=true/false (mutedUntil, null — навсегда), preview, sound, vibrate (null — не менять)")
    public ChatWebDtos.ChatResponse updateNotifications(@AuthenticationPrincipal AuthenticatedUser principal,
                                                        @PathVariable UUID chatId,
                                                        @RequestBody(required = false) ChatWebDtos.ChatNotificationSettingsRequest request) {
        boolean muteChange = request != null && request.muted() != null;
        Instant mutedUntil = null;
        if (muteChange && Boolean.TRUE.equals(request.muted())) {
            mutedUntil = request.mutedUntil() != null ? request.mutedUntil() : Instant.now().plus(java.time.Duration.ofDays(3650));
        }
        return mapper.toChatResponse(chatService.updateNotificationSettings(principal.userId(), chatId, mutedUntil,
                request == null ? null : request.preview(),
                request == null ? null : request.sound(),
                request == null ? null : request.vibrate(),
                muteChange));
    }

    @PutMapping("/{chatId}/pin")
    @Operation(summary = "Закрепить чат у себя (в списке закреплённые сверху)")
    public ChatWebDtos.ChatResponse pinChat(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatService.setChatPinned(principal.userId(), chatId, true));
    }

    @DeleteMapping("/{chatId}/pin")
    @Operation(summary = "Открепить чат")
    public ChatWebDtos.ChatResponse unpinChat(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        return mapper.toChatResponse(chatService.setChatPinned(principal.userId(), chatId, false));
    }

    @PutMapping("/{chatId}/pinned-messages/{messageId}")
    @Operation(summary = "Закрепить сообщение в шапке чата (одно на чат; GROUP/CHANNEL — OWNER/ADMIN)")
    public MessageWebDtos.MessageResponse pinMessage(@AuthenticationPrincipal AuthenticatedUser principal,
                                                     @PathVariable UUID chatId,
                                                     @PathVariable UUID messageId) {
        return mapper.toMessageResponse(chatService.pinMessage(principal.userId(), chatId, messageId));
    }

    @DeleteMapping("/{chatId}/pinned-messages")
    @Operation(summary = "Снять закрепление сообщения")
    public ResponseEntity<Void> unpinMessage(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        chatService.unpinMessage(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{chatId}/messages")
    @Operation(summary = "Очистить историю чата (GROUP/CHANNEL — OWNER/ADMIN)")
    public ResponseEntity<Void> clearHistory(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        chatService.clearHistory(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{chatId}/leave")
    @Operation(summary = "Выйти из группы/канала (владелец сначала передаёт владение или удаляет чат)")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        chatService.leaveChat(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{chatId}")
    @Operation(summary = "Удалить группу/канал (только OWNER): сообщения, файлы, уведомления, участники")
    public ResponseEntity<Void> deleteChat(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        chatService.deleteChat(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }
}
