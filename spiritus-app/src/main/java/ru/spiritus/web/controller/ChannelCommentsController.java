package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.domain.Message;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** #253: «Комментарии канала» — общая лента комментариев ко всем постам, только для OWNER/ADMIN. */
@RestController
@RequestMapping("/api/chats")
@Tag(name = "Channel comments")
@SecurityRequirement(name = "bearerAuth")
public class ChannelCommentsController {
    private final MessageService messageService;
    private final ApiMapper mapper;

    public ChannelCommentsController(MessageService messageService, ApiMapper mapper) {
        this.messageService = messageService;
        this.mapper = mapper;
    }

    @GetMapping("/comment-threads")
    @Operation(summary = "Каналы, где я администратор: последний комментарий и число непрочитанных")
    public List<MessageWebDtos.CommentThreadResponse> threads(@AuthenticationPrincipal AuthenticatedUser principal) {
        var threads = messageService.listCommentThreads(principal.userId());
        List<Message> last = threads.stream().map(MessageService.CommentThreadSummary::lastComment)
                .filter(Objects::nonNull).toList();
        Map<UUID, MessageWebDtos.MessageResponse> byId = mapper.toMessageResponses(last).stream()
                .collect(Collectors.toMap(MessageWebDtos.MessageResponse::id, Function.identity()));
        return threads.stream().map(t -> new MessageWebDtos.CommentThreadResponse(t.chatId(), t.title(),
                t.lastComment() == null ? null : byId.get(t.lastComment().getId()), t.unreadCount())).toList();
    }

    @GetMapping("/{chatId}/comments")
    @Operation(summary = "Комментарии всех постов канала, новейшие первыми (курсор; posts — посты этой страницы)")
    public MessageWebDtos.ChannelCommentsResponse comments(@AuthenticationPrincipal AuthenticatedUser principal,
                                                           @PathVariable UUID chatId,
                                                           @RequestParam(required = false) String cursor,
                                                           @RequestParam(defaultValue = "50") int limit) {
        var page = messageService.listChannelComments(principal.userId(), chatId, cursor, limit);
        return new MessageWebDtos.ChannelCommentsResponse(mapper.toMessageResponses(page.items()),
                mapper.toMessageResponses(page.posts()), page.nextCursor(), page.unreadCount());
    }

    @PostMapping("/{chatId}/comments/read")
    @Operation(summary = "Отметить прочитанными комментарии под всеми постами канала")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId) {
        messageService.markChannelCommentsRead(principal.userId(), chatId);
        return ResponseEntity.noContent().build();
    }
}
