package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/chats/{chatId}/messages")
@Tag(name = "Messages")
@SecurityRequirement(name = "bearerAuth")
public class MessageController {
    private final MessageService messageService;
    private final ApiMapper mapper;
    private final ru.spiritus.application.service.BotCallbackService botCallbacks;

    private final ru.spiritus.application.service.ReactionService reactionService;

    private final ru.spiritus.application.service.LinkPreviewService linkPreviewService;

    public MessageController(MessageService messageService, ApiMapper mapper,
                             ru.spiritus.application.service.ReactionService reactionService,
                             ru.spiritus.application.service.LinkPreviewService linkPreviewService,
                             ru.spiritus.application.service.BotCallbackService botCallbacks) {
        this.botCallbacks = botCallbacks;
        this.linkPreviewService = linkPreviewService;
        this.messageService = messageService;
        this.mapper = mapper;
        this.reactionService = reactionService;
    }

    @PostMapping("/{messageId}/callback")
    @Operation(summary = "#690: нажатие inline-кнопки сообщения бота/системы; ответ бота или {} через 10 с (асинхронно)")
    public java.util.concurrent.CompletableFuture<MessageWebDtos.CallbackAnswerResponse> callback(
            @AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId, @PathVariable UUID messageId,
            @Valid @RequestBody MessageWebDtos.CallbackRequest request) {
        return botCallbacks.callback(principal.userId(), principal.sessionId(), chatId, messageId, request.data()).thenApply(a ->
                a.text() == null && a.url() == null && !a.showAlert()
                        ? new MessageWebDtos.CallbackAnswerResponse(null, null, null)
                        : new MessageWebDtos.CallbackAnswerResponse(a.text(), a.showAlert(), a.url()));
    }

    @PostMapping
    @Operation(summary = "Отправить сообщение (+ attachmentIds; body может быть пустым при вложениях; parentMessageId — комментарий к посту канала)")
    public ResponseEntity<MessageWebDtos.MessageResponse> send(@AuthenticationPrincipal AuthenticatedUser principal,
                                                               @PathVariable UUID chatId,
                                                               @Valid @RequestBody MessageWebDtos.SendMessageRequest request) {
        var message = messageService.sendMessage(principal.userId(), chatId, request.body(), request.attachmentIds(),
                request.parentMessageId(), request.stickerId(), request.nonce(), request.replyToMessageId(),
                request.clientNonce(), request.quoteText(), request.quoteOffset(), request.topicId(),
                request.contactUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toMessageResponse(message));
    }

    @PostMapping("/forward")
    @Operation(summary = "Переслать сообщение в другой диалог (sourceMessageId; пометка «Переслано от @nickname»)")
    public ResponseEntity<MessageWebDtos.MessageResponse> forward(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                  @PathVariable UUID chatId,
                                                                  @Valid @RequestBody MessageWebDtos.ForwardMessageRequest request) {
        var message = messageService.forwardMessage(principal.userId(), chatId, request.sourceMessageId());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toMessageResponse(message));
    }

    @GetMapping("/search")
    @Operation(summary = "Поиск по тексту сообщений в чате (?query=&cursor=&limit=)")
    public MessageWebDtos.MessagePageResponse search(@AuthenticationPrincipal AuthenticatedUser principal,
                                                     @PathVariable UUID chatId,
                                                     @RequestParam(required = false) String query,
                                                     @RequestParam(required = false) String cursor,
                                                     @RequestParam(defaultValue = "50") int limit) {
        var page = messageService.searchMessages(principal.userId(), chatId, query, cursor, limit);
        return toPage(page);
    }

    @GetMapping("/{postId}/comments")
    @Operation(summary = "Комментарии к посту канала (курсорная пагинация)")
    public MessageWebDtos.MessagePageResponse comments(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID chatId,
                                                       @PathVariable UUID postId,
                                                       @RequestParam(required = false) String cursor,
                                                       @RequestParam(defaultValue = "50") int limit) {
        var page = messageService.listComments(principal.userId(), chatId, postId, cursor, limit);
        return toPage(page);
    }

    @PostMapping("/{postId}/comments/read")
    @Operation(summary = "Отметить тред комментариев под постом прочитанным (#83; маркер на сервере — виден со всех устройств)")
    public ResponseEntity<Void> markCommentsRead(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId,
                                                 @PathVariable UUID postId) {
        messageService.markCommentsRead(principal.userId(), chatId, postId, Instant.now());
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @Operation(summary = "История (after/before + limit); фильтр ?type=MEDIA|LINKS|DOCUMENTS; ?topicId= — лента темы форума (#424)")
    public MessageWebDtos.MessagePageResponse history(@AuthenticationPrincipal AuthenticatedUser principal,
                                                      @PathVariable UUID chatId,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant before,
                                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant after,
                                                      @RequestParam(required = false) String type,
                                                      @RequestParam(required = false) UUID topicId,
                                                      @RequestParam(defaultValue = "50") int limit) {
        var filter = parseFilter(type);
        var messages = messageService.getHistory(principal.userId(), chatId, before, after, limit, filter, topicId);
        return new MessageWebDtos.MessagePageResponse(mapper.toMessageResponses(messages), null);
    }

    @GetMapping("/{messageId}/read-receipts")
    @Operation(summary = "Кто прочитал сообщение (по lastReadAt участников; виден отправителю)")
    public MessageWebDtos.ReadReceiptsResponse readReceipts(@AuthenticationPrincipal AuthenticatedUser principal,
                                                            @PathVariable UUID chatId,
                                                            @PathVariable UUID messageId) {
        var receipts = messageService.getReadReceipts(principal.userId(), chatId, messageId);
        return new MessageWebDtos.ReadReceiptsResponse(
                receipts.messageId(),
                mapper.toReaderInfoResponses(receipts.readBy()),
                mapper.toReaderInfoResponses(receipts.unreadBy()));
    }

    @GetMapping("/{messageId}")
    @Operation(summary = "Одно сообщение (клиент подтягивает его по SSE-событию message.updated/deleted)")
    public MessageWebDtos.MessageResponse get(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @PathVariable UUID chatId,
                                              @PathVariable UUID messageId) {
        return mapper.toMessageResponse(messageService.getMessage(principal.userId(), chatId, messageId));
    }

    @GetMapping("/{messageId}/link-preview/image")
    @Operation(summary = "Картинка превью ссылки сообщения (#19); 404 — нет")
    public ResponseEntity<byte[]> linkPreviewImage(@AuthenticationPrincipal AuthenticatedUser principal,
                                                   @PathVariable UUID chatId,
                                                   @PathVariable UUID messageId) {
        var message = messageService.getMessage(principal.userId(), chatId, messageId); // доступ: участник чата
        if (message.isDeleted()) throw ApiException.notFound("link preview image not found");
        var image = linkPreviewService.image(messageId);
        if (image == null) throw ApiException.notFound("link preview image not found");
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(image.contentType()))
                .header("Cache-Control", "private, max-age=86400")
                .body(image.bytes());
    }

    @PatchMapping("/{messageId}")
    @Operation(summary = "Редактировать своё сообщение")
    public MessageWebDtos.MessageResponse edit(@AuthenticationPrincipal AuthenticatedUser principal,
                                               @PathVariable UUID chatId,
                                               @PathVariable UUID messageId,
                                               @Valid @RequestBody MessageWebDtos.EditMessageRequest request) {
        return mapper.toMessageResponse(messageService.editOwn(principal.userId(), chatId, messageId, request.body()));
    }

    @DeleteMapping("/{messageId}")
    @Operation(summary = "Мягко удалить своё сообщение")
    public MessageWebDtos.MessageResponse delete(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID chatId,
                                                 @PathVariable UUID messageId) {
        return mapper.toMessageResponse(messageService.deleteOwn(principal.userId(), chatId, messageId));
    }

    @PutMapping("/{messageId}/reaction")
    @Operation(summary = "Поставить реакцию (один эмодзи; заменяет прежнюю реакцию пользователя)")
    public MessageWebDtos.MessageResponse react(@AuthenticationPrincipal AuthenticatedUser principal,
                                                @PathVariable UUID chatId,
                                                @PathVariable UUID messageId,
                                                @Valid @RequestBody MessageWebDtos.ReactionRequest request) {
        return mapper.toMessageResponse(reactionService.react(principal.userId(), chatId, messageId, request.emoji()));
    }

    @DeleteMapping("/{messageId}/reaction")
    @Operation(summary = "Снять свою реакцию")
    public MessageWebDtos.MessageResponse unreact(@AuthenticationPrincipal AuthenticatedUser principal,
                                                  @PathVariable UUID chatId,
                                                  @PathVariable UUID messageId) {
        return mapper.toMessageResponse(reactionService.unreact(principal.userId(), chatId, messageId));
    }

    @GetMapping("/{messageId}/reactions")
    @Operation(summary = "Кто поставил реакцию (#59): пользователи с эмодзи, свежие сверху")
    public List<MessageWebDtos.ReactionUserResponse> reactedUsers(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                  @PathVariable UUID chatId,
                                                                  @PathVariable UUID messageId) {
        return reactionService.reactedUsers(principal.userId(), chatId, messageId).stream()
                .map(r -> new MessageWebDtos.ReactionUserResponse(
                        r.userId(), r.displayName(), r.username(), r.avatarUrl(), r.emoji(), r.createdAt()))
                .toList();
    }

    private MessageWebDtos.MessagePageResponse toPage(MessageService.CursorPage page) {
        return new MessageWebDtos.MessagePageResponse(mapper.toMessageResponses(page.items()), page.nextCursor());
    }

    private MessageRepository.Filter parseFilter(String type) {
        if (type == null || type.isBlank()) return MessageRepository.Filter.NONE;
        try {
            return MessageRepository.Filter.valueOf(type.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.validation("type must be MEDIA, LINKS or DOCUMENTS");
        }
    }
}
