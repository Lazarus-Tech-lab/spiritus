package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.ChatTopicService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.ChatTopicWebDtos;
import ru.spiritus.web.dto.ChatWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.UUID;

/** #424: форум (темы) в группах. */
@RestController
@RequestMapping("/api/chats/{chatId}")
@Tag(name = "Topics")
@SecurityRequirement(name = "bearerAuth")
public class ChatTopicController {
    private final ChatTopicService topicService;
    private final ChatService chatService;
    private final ApiMapper mapper;

    public ChatTopicController(ChatTopicService topicService, ChatService chatService, ApiMapper mapper) {
        this.topicService = topicService;
        this.chatService = chatService;
        this.mapper = mapper;
    }

    @PatchMapping("/forum")
    @Operation(summary = "Включить/выключить режим тем в группе (OWNER/ADMIN); при включении создаётся «General»")
    public ChatWebDtos.ChatResponse setForum(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                             @RequestBody ChatTopicWebDtos.ForumRequest request) {
        topicService.setForum(principal.userId(), chatId, request != null && request.enabled());
        return mapper.toChatResponse(chatService.getChat(principal.userId(), chatId));
    }

    @GetMapping("/topics")
    @Operation(summary = "Темы форума: заголовок, цвет/эмодзи, closed, lastMessage, unreadCount (General — первая)")
    public List<ChatTopicWebDtos.TopicResponse> list(@AuthenticationPrincipal AuthenticatedUser principal,
                                                     @PathVariable UUID chatId) {
        var views = topicService.list(principal.userId(), chatId);
        var lastMessages = mapper.toMessageResponses(views.stream()
                .map(ChatTopicService.TopicView::lastMessage).filter(java.util.Objects::nonNull).toList());
        var byId = lastMessages.stream().collect(java.util.stream.Collectors.toMap(r -> r.id(), r -> r));
        return views.stream().map(v -> toResponse(v, v.lastMessage() == null ? null : byId.get(v.lastMessage().getId()))).toList();
    }

    @PostMapping("/topics")
    @Operation(summary = "Создать тему (любой участник форума)")
    public ResponseEntity<ChatTopicWebDtos.TopicResponse> create(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                 @PathVariable UUID chatId,
                                                                 @RequestBody ChatTopicWebDtos.CreateTopicRequest request) {
        var view = topicService.create(principal.userId(), chatId, request == null ? null : request.title(),
                request == null ? null : request.iconColor(), request == null ? null : request.iconEmoji());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(view, null));
    }

    @PatchMapping("/topics/{topicId}")
    @Operation(summary = "Переименовать/сменить иконку/закрыть или открыть тему (автор темы, OWNER/ADMIN)")
    public ChatTopicWebDtos.TopicResponse update(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId, @PathVariable UUID topicId,
                                                 @RequestBody ChatTopicWebDtos.UpdateTopicRequest request) {
        var view = topicService.update(principal.userId(), chatId, topicId, request.title(), request.iconColor(),
                request.iconEmoji(), request.closed());
        return toResponse(view, null);
    }

    @PatchMapping("/topics/{topicId}/notifications")
    @Operation(summary = "Уведомления темы у себя: muted=true/false, mutedUntil (null при muted=true — навсегда); любой участник, General тоже")
    public ChatTopicWebDtos.TopicResponse notifications(@AuthenticationPrincipal AuthenticatedUser principal,
                                                        @PathVariable UUID chatId, @PathVariable UUID topicId,
                                                        @RequestBody ChatTopicWebDtos.TopicNotificationsRequest request) {
        var view = topicService.setMute(principal.userId(), chatId, topicId,
                request != null && Boolean.TRUE.equals(request.muted()), request == null ? null : request.mutedUntil());
        return toResponse(view, null);
    }

    @DeleteMapping("/topics/{topicId}")
    @Operation(summary = "Удалить тему вместе с сообщениями (автор темы, OWNER/ADMIN); «General» не удаляется")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser principal,
                                       @PathVariable UUID chatId, @PathVariable UUID topicId) {
        topicService.delete(principal.userId(), chatId, topicId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/topics/{topicId}/read")
    @Operation(summary = "Отметить тему прочитанной (общий lastReadAt чата не меняется)")
    public ResponseEntity<Void> read(@AuthenticationPrincipal AuthenticatedUser principal,
                                     @PathVariable UUID chatId, @PathVariable UUID topicId) {
        topicService.markRead(principal.userId(), chatId, topicId);
        return ResponseEntity.noContent().build();
    }

    private static ChatTopicWebDtos.TopicResponse toResponse(ChatTopicService.TopicView v,
                                                             ru.spiritus.web.dto.MessageWebDtos.MessageResponse last) {
        var t = v.topic();
        return new ChatTopicWebDtos.TopicResponse(t.getId(), t.getTitle(), t.getIconColor(), t.getIconEmoji(), t.isGeneral(),
                t.isClosed(), t.getCreatedBy(), last, v.unreadCount(), t.getLastMessageAt(), v.mutedUntil());
    }
}
