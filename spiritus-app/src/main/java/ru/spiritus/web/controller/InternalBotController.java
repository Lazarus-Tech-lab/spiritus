package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.service.BotActionPolicy;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.application.service.PollService;
import ru.spiritus.application.service.ReactionService;
import ru.spiritus.web.dto.InternalBotWebDtos.PollDto;
import ru.spiritus.web.dto.InternalBotWebDtos.PollOptionDto;
import ru.spiritus.web.dto.InternalBotWebDtos.PollRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.PollSendResponse;
import ru.spiritus.web.dto.InternalBotWebDtos.ReactionRequest;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.Poll;
import ru.spiritus.domain.User;
import ru.spiritus.web.dto.InternalBotWebDtos.CommandDto;
import ru.spiritus.web.dto.InternalBotWebDtos.CommandsRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.CopyRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.EditRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.FileResponse;
import ru.spiritus.web.dto.InternalBotWebDtos.ForwardRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.ProfileDto;
import ru.spiritus.web.dto.InternalBotWebDtos.UrlFileRequest;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.Bot;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestHeader;
import jakarta.servlet.http.HttpServletRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.SendRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.SendResponse;
import ru.spiritus.web.dto.InternalBotWebDtos.TypingRequest;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * #714: внутренний API действий бота (вызывает spiritus-bot-api; доступ — по общему секрету, см. InternalSecretFilter).
 * Права и события — как у обычной отправки: делегируем в {@link MessageService}. #696: кнопки, ответ, правка,
 * удаление, «печатает», команды; правила 403/404 — в {@link BotActionPolicy}.
 */
@RestController
@RequestMapping("/internal/bots/{botUserId}")
@Hidden
public class InternalBotController {
    static final int MAX_COMMANDS = 100;

    private final MessageService messageService;
    private final BotRepository bots;
    private final UserRepository users;
    private final BotActionPolicy policy;
    private final ChatRepository chats;
    private final AttachmentService attachments;
    private final UserService userService;
    private final PollService pollService;
    private final ReactionService reactionService;
    private final ru.spiritus.application.service.ChatTopicService chatTopics;
    private final ru.spiritus.application.service.ChatService chatService;
    private final ru.spiritus.application.service.ChatRestrictionPolicy restrictions;

    public InternalBotController(MessageService messageService, BotRepository bots, UserRepository users,
                                 BotActionPolicy policy, ChatRepository chats, AttachmentService attachments,
                                 UserService userService, PollService pollService, ReactionService reactionService,
                                 ru.spiritus.application.service.ChatTopicService chatTopics,
                                 ru.spiritus.application.service.ChatService chatService,
                                 ru.spiritus.application.service.ChatRestrictionPolicy restrictions) {
        this.restrictions = restrictions;
        this.chatService = chatService;
        this.chatTopics = chatTopics;
        this.pollService = pollService;
        this.reactionService = reactionService;
        this.attachments = attachments;
        this.userService = userService;
        this.messageService = messageService;
        this.bots = bots;
        this.users = users;
        this.policy = policy;
        this.chats = chats;
    }

    private void requireBot(UUID botUserId) {
        if (bots.findByUserId(botUserId).isEmpty()) throw ApiException.notFound("bot");
        // SYSTEM-аккаунты (@spiritus, @botfather) через Bot API не пишут — только свои сервисы app.
        if (users.findById(botUserId).map(User::isSystem).orElse(true)) throw ApiException.forbidden("bot is not allowed");
    }

    private SendResponse toResponse(Message m) {
        return new SendResponse(m.getId(), m.getChatId(), m.getChatSeq() == null ? 0L : m.getChatSeq(),
                m.getCreatedAt(), m.getReplyMarkup(), m.getEditedAt(), List.of(), chatTopics.threadNumOf(m));
    }

    private SendResponse toResponseWithFiles(Message m) {
        return new SendResponse(m.getId(), m.getChatId(), m.getChatSeq() == null ? 0L : m.getChatSeq(),
                m.getCreatedAt(), m.getReplyMarkup(), m.getEditedAt(),
                attachments.forMessage(m.getId()).stream().map(InternalBotController::toFile).toList(),
                chatTopics.threadNumOf(m));
    }

    private static FileResponse toFile(Attachment a) {
        return new FileResponse(a.getId(), a.getKind().name(), a.getFileName(), a.getContentType(), a.getSizeBytes(),
                a.getDurationSec());
    }

    @PostMapping("/messages")
    public ResponseEntity<SendResponse> send(@PathVariable UUID botUserId, @RequestBody SendRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        boolean hasFiles = request.stickerId() != null
                || (request.attachmentIds() != null && request.attachmentIds().stream().anyMatch(java.util.Objects::nonNull));
        if (!hasFiles && (request.text() == null || request.text().isBlank())) {
            throw ApiException.validation("text must not be blank");
        }
        policy.checkSend(botUserId, request.chatId());
        List<UUID> files = attachments.resolveForBotSend(botUserId, request.attachmentIds());
        Message m = messageService.sendMessage(botUserId, request.chatId(), request.text(), files, null,
                request.stickerId(), null, request.replyToMessageId(), null, null, null, request.topicId(), null, request.replyMarkup());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponseWithFiles(m));
    }

    // ---- опросы и реакции (#749) ----

    private static PollDto toPoll(PollService.PollView v) {
        return new PollDto(v.id(), v.question(), v.multiple(), v.anonymous(), v.closed(), v.voters(),
                v.options().stream().map(o -> new PollOptionDto(o.text(), o.votes())).toList());
    }

    @PostMapping("/polls")
    public ResponseEntity<PollSendResponse> sendPoll(@PathVariable UUID botUserId, @RequestBody PollRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        policy.checkSend(botUserId, request.chatId());
        Message m = pollService.create(botUserId, request.chatId(), Poll.POLL, request.question(), request.options(),
                request.multiple(), request.anonymous(), null, request.replyToMessageId(), request.topicId());
        return ResponseEntity.status(HttpStatus.CREATED).body(new PollSendResponse(m.getId(), m.getChatId(),
                m.getChatSeq() == null ? 0L : m.getChatSeq(), m.getCreatedAt(), toPoll(pollService.view(m.getId())),
                chatTopics.threadNumOf(m)));
    }

    @PostMapping("/messages/{messageId}/poll/close")
    public PollDto stopPoll(@PathVariable UUID botUserId, @PathVariable UUID messageId, @RequestParam UUID chatId) {
        requireBot(botUserId);
        policy.requireAccessible(chatId);
        return toPoll(pollService.closeByBot(botUserId, chatId, messageId));
    }

    @PutMapping("/messages/{messageId}/reaction")
    public ResponseEntity<Void> react(@PathVariable UUID botUserId, @PathVariable UUID messageId,
                                      @RequestBody ReactionRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        policy.requireAccessible(request.chatId());
        reactionService.react(botUserId, request.chatId(), messageId, request.emoji());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/messages/{messageId}/reaction")
    public ResponseEntity<Void> unreact(@PathVariable UUID botUserId, @PathVariable UUID messageId,
                                        @RequestParam UUID chatId) {
        requireBot(botUserId);
        policy.requireAccessible(chatId);
        reactionService.unreact(botUserId, chatId, messageId);
        return ResponseEntity.noContent().build();
    }

    // ---- пересылка и копирование (#735) ----

    @PostMapping("/messages/forward")
    public ResponseEntity<SendResponse> forward(@PathVariable UUID botUserId, @RequestBody ForwardRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null || request.fromChatId() == null || request.messageId() == null) {
            throw ApiException.validation("chatId, fromChatId and messageId are required");
        }
        policy.checkSend(botUserId, request.chatId());
        policy.requireAccessible(request.fromChatId());
        Message m = messageService.forwardByBot(botUserId, request.chatId(), request.fromChatId(), request.messageId(),
                request.topicId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponseWithFiles(m));
    }

    @PostMapping("/messages/copy")
    public ResponseEntity<SendResponse> copy(@PathVariable UUID botUserId, @RequestBody CopyRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null || request.fromChatId() == null || request.messageId() == null) {
            throw ApiException.validation("chatId, fromChatId and messageId are required");
        }
        policy.checkSend(botUserId, request.chatId());
        policy.requireAccessible(request.fromChatId());
        Message m = messageService.copyByBot(botUserId, request.chatId(), request.fromChatId(), request.messageId(),
                request.replaceCaption(), request.caption(), request.replyMarkup(), request.replyToMessageId(), request.topicId());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(m));
    }

    // ---- файлы (#735): file_id Bot API = id вложения ----

    /** Тело — содержимое файла (octet-stream); имя, вид и тип — в заголовках (имя в percent-encoding UTF-8). */
    @PostMapping(value = "/files", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<FileResponse> uploadFile(@PathVariable UUID botUserId, HttpServletRequest http,
                                                   @RequestHeader(value = "X-File-Name", required = false) String name,
                                                   @RequestHeader(value = "X-Kind", required = false) String kind,
                                                   @RequestHeader(value = "X-Content-Type", required = false) String contentType,
                                                   @RequestHeader(value = "X-Duration", required = false) Integer duration)
            throws java.io.IOException {
        requireBot(botUserId);
        long size = http.getContentLengthLong();
        if (size <= 0) throw ApiException.validation("file is empty");
        String decoded = name == null ? null : java.net.URLDecoder.decode(name, java.nio.charset.StandardCharsets.UTF_8);
        Attachment a = attachments.upload(botUserId, decoded, contentType, size, kind, duration, null, http.getInputStream());
        return ResponseEntity.status(HttpStatus.CREATED).body(toFile(a));
    }

    @PostMapping("/files/url")
    public ResponseEntity<FileResponse> uploadFileByUrl(@PathVariable UUID botUserId, @RequestBody UrlFileRequest request) {
        requireBot(botUserId);
        if (request == null || request.url() == null || request.url().isBlank()) throw ApiException.validation("wrong HTTP URL");
        Attachment a = attachments.uploadFromUrlForBot(botUserId, request.url(), request.kind(), request.durationSec());
        return ResponseEntity.status(HttpStatus.CREATED).body(toFile(a));
    }

    @GetMapping("/files/{fileId}")
    public FileResponse file(@PathVariable UUID botUserId, @PathVariable UUID fileId) {
        requireBot(botUserId);
        return toFile(attachments.requireBotAccess(botUserId, fileId));
    }

    @GetMapping("/files/{fileId}/content")
    public ResponseEntity<InputStreamResource> fileContent(@PathVariable UUID botUserId, @PathVariable UUID fileId) {
        requireBot(botUserId);
        AttachmentService.AttachmentContent c = attachments.botContent(botUserId, fileId);
        MediaType type;
        try {
            type = MediaType.parseMediaType(c.contentType());
        } catch (RuntimeException e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok().contentType(type).contentLength(c.sizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .body(new InputStreamResource(c.input()));
    }

    // ---- имя и описания бота (#735) ----

    @GetMapping("/profile")
    public ProfileDto profile(@PathVariable UUID botUserId) {
        requireBot(botUserId);
        Bot bot = bots.findByUserId(botUserId).orElseThrow(() -> ApiException.notFound("bot"));
        String name = users.findById(botUserId).map(User::getDisplayName).orElse("");
        return new ProfileDto(name, bot.getDescription() == null ? "" : bot.getDescription(),
                bot.getAbout() == null ? "" : bot.getAbout());
    }

    @PutMapping("/profile")
    public ProfileDto setProfile(@PathVariable UUID botUserId, @RequestBody ProfileDto request) {
        requireBot(botUserId);
        if (request == null) throw ApiException.validation("profile is required");
        Bot bot = bots.findByUserId(botUserId).orElseThrow(() -> ApiException.notFound("bot"));
        User user = users.findById(botUserId).orElseThrow(() -> ApiException.notFound("bot"));
        boolean userChanged = false;
        if (request.name() != null) {
            String name = request.name().trim();
            if (name.isEmpty() || name.codePointCount(0, name.length()) > 64) throw ApiException.validation("invalid bot name");
            if (!name.equals(user.getDisplayName())) {
                user.rename(name);
                userChanged = true;
            }
        }
        try {
            bot.updateProfile(request.description(), request.shortDescription());
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        bots.save(bot);
        if (userChanged) {
            users.save(user);
            userService.publishUserUpdated(botUserId);
        }
        return profile(botUserId);
    }

    @PatchMapping("/messages/{messageId}")
    public SendResponse edit(@PathVariable UUID botUserId, @PathVariable UUID messageId, @RequestBody EditRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        if (!request.markupOnly() && (request.text() == null || request.text().isBlank())) {
            throw ApiException.validation("text must not be blank");
        }
        policy.requireAccessible(request.chatId());
        return toResponse(messageService.editByBot(botUserId, request.chatId(), messageId,
                request.markupOnly() ? null : request.text(), request.replyMarkup()));
    }

    @DeleteMapping("/messages/{messageId}")
    public ResponseEntity<Void> delete(@PathVariable UUID botUserId, @PathVariable UUID messageId,
                                       @RequestParam UUID chatId) {
        requireBot(botUserId);
        policy.requireAccessible(chatId);
        messageService.deleteByBot(botUserId, chatId, messageId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/typing")
    public ResponseEntity<Void> typing(@PathVariable UUID botUserId, @RequestBody TypingRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        policy.requireAccessible(request.chatId());
        messageService.typing(botUserId, request.chatId());
        return ResponseEntity.noContent().build();
    }

    // ---- команды (setMyCommands / getMyCommands / deleteMyCommands) ----

    private BotCommand.Scope scope(String scope, UUID chatId, UUID botUserId) {
        BotCommand.Scope sc;
        try {
            sc = scope == null || scope.isBlank() ? BotCommand.Scope.DEFAULT
                    : BotCommand.Scope.valueOf(scope.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.validation("unsupported scope");
        }
        if (sc == BotCommand.Scope.CHAT) {
            if (chatId == null) throw ApiException.validation("chatId is required for CHAT scope");
            policy.requireAccessible(chatId);
            if (chats.findParticipant(chatId, botUserId).isEmpty()) throw ApiException.notFound("chat");
        }
        return sc;
    }

    // ---- участники чата (#698) ----

    /** Статус одного пользователя в чате; не участник — left. */
    @GetMapping("/chats/{chatId}/members/{userId}")
    public ru.spiritus.web.dto.InternalBotWebDtos.MemberDto member(@PathVariable UUID botUserId, @PathVariable UUID chatId,
                                                                   @PathVariable UUID userId) {
        requireBot(botUserId);
        var participants = policy.requireBotMember(botUserId, chatId);
        var role = participants.stream().filter(p -> p.getUserId().equals(userId)).findFirst()
                .map(ru.spiritus.domain.ChatParticipant::getRole).orElse(null);
        String status = ru.spiritus.application.service.BotUpdateRouting.status(role);
        if (role == null) return new ru.spiritus.web.dto.InternalBotWebDtos.MemberDto(userId, status);
        var restriction = restrictions.findActive(chatId, userId, java.time.Instant.now()).orElse(null); // #752
        if (restriction == null) return new ru.spiritus.web.dto.InternalBotWebDtos.MemberDto(userId, status);
        return new ru.spiritus.web.dto.InternalBotWebDtos.MemberDto(userId, ru.spiritus.application.service.BotUpdateRouting.RESTRICTED,
                new ru.spiritus.web.dto.InternalBotWebDtos.RestrictionsDto(restriction.canSendMessages(), restriction.canSendMedia(),
                        restriction.canSendPolls(), restriction.canSendOther(), restriction.untilDate()));
    }

    /** Администраторы и владелец чата (creator первым). */
    @GetMapping("/chats/{chatId}/admins")
    public List<ru.spiritus.web.dto.InternalBotWebDtos.MemberDto> admins(@PathVariable UUID botUserId, @PathVariable UUID chatId) {
        requireBot(botUserId);
        return policy.requireBotMember(botUserId, chatId).stream()
                .filter(p -> ru.spiritus.application.service.BotUpdateRouting.isAdminRole(p.getRole()))
                .sorted(java.util.Comparator.comparing((ru.spiritus.domain.ChatParticipant p) -> p.getRole() != ru.spiritus.domain.ParticipantRole.OWNER))
                .map(p -> new ru.spiritus.web.dto.InternalBotWebDtos.MemberDto(p.getUserId(),
                        ru.spiritus.application.service.BotUpdateRouting.status(p.getRole())))
                .toList();
    }

    @GetMapping("/chats/{chatId}/member-count")
    public ru.spiritus.web.dto.InternalBotWebDtos.CountDto memberCount(@PathVariable UUID botUserId, @PathVariable UUID chatId) {
        requireBot(botUserId);
        return new ru.spiritus.web.dto.InternalBotWebDtos.CountDto(policy.requireBotMember(botUserId, chatId).size());
    }

    // ---- модерация и закрепление (#748) ----

    @PostMapping("/chats/{chatId}/bans")
    public ResponseEntity<Void> ban(@PathVariable UUID botUserId, @PathVariable UUID chatId,
                                    @RequestBody ru.spiritus.web.dto.InternalBotWebDtos.BanRequest request) {
        requireBot(botUserId);
        if (request == null || request.userId() == null) throw ApiException.validation("userId is required");
        chatService.banByBot(botUserId, chatId, request.userId(), request.untilDate());
        return ResponseEntity.noContent().build();
    }

    /** #752: restrictChatMember — права участника без исключения из чата; полный набор прав снимает ограничение. */
    @PostMapping("/chats/{chatId}/restrictions")
    public ResponseEntity<Void> restrict(@PathVariable UUID botUserId, @PathVariable UUID chatId,
                                         @RequestBody ru.spiritus.web.dto.InternalBotWebDtos.RestrictRequest request) {
        requireBot(botUserId);
        if (request == null || request.userId() == null) throw ApiException.validation("userId is required");
        chatService.restrictByBot(botUserId, chatId, request.userId(), request.canSendMessages(), request.canSendMedia(),
                request.canSendPolls(), request.canSendOther(), request.untilDate());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/chats/{chatId}/bans/{userId}")
    public ResponseEntity<Void> unban(@PathVariable UUID botUserId, @PathVariable UUID chatId, @PathVariable UUID userId,
                                      @RequestParam(defaultValue = "false") boolean onlyIfBanned) {
        requireBot(botUserId);
        chatService.unbanByBot(botUserId, chatId, userId, onlyIfBanned);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/chats/{chatId}/pin")
    public ResponseEntity<Void> pin(@PathVariable UUID botUserId, @PathVariable UUID chatId,
                                    @RequestBody ru.spiritus.web.dto.InternalBotWebDtos.PinRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatSeq() == null) throw ApiException.validation("chatSeq is required");
        chatService.pinByBot(botUserId, chatId, request.chatSeq());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/chats/{chatId}/pin")
    public ResponseEntity<Void> unpin(@PathVariable UUID botUserId, @PathVariable UUID chatId,
                                      @RequestParam(required = false) Long chatSeq) {
        requireBot(botUserId);
        chatService.unpinByBot(botUserId, chatId, chatSeq);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/commands")
    public List<CommandDto> commands(@PathVariable UUID botUserId, @RequestParam(required = false) String scope,
                                     @RequestParam(required = false) UUID chatId,
                                     @RequestParam(required = false) String language) {
        requireBot(botUserId);
        return bots.findCommands(botUserId, scope(scope, chatId, botUserId), chatId, language).stream()
                .map(c -> new CommandDto(c.getCommand(), c.getDescription())).toList();
    }

    @PutMapping("/commands")
    public ResponseEntity<Void> setCommands(@PathVariable UUID botUserId, @RequestParam(required = false) String scope,
                                            @RequestParam(required = false) UUID chatId,
                                            @RequestParam(required = false) String language,
                                            @RequestBody CommandsRequest request) {
        requireBot(botUserId);
        BotCommand.Scope sc = scope(scope, chatId, botUserId);
        List<CommandDto> in = request == null || request.commands() == null ? List.of() : request.commands();
        if (in.size() > MAX_COMMANDS) throw ApiException.validation("too many commands (max " + MAX_COMMANDS + ")");
        List<BotCommand> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (CommandDto c : in) {
            if (c == null || !seen.add(String.valueOf(c.command()))) throw ApiException.validation("invalid or duplicate command");
            try {
                list.add(new BotCommand(UUID.randomUUID(), botUserId, sc, chatId, language, c.command(), c.description()));
            } catch (IllegalArgumentException e) {
                throw ApiException.validation(e.getMessage());
            }
        }
        bots.replaceCommands(botUserId, sc, chatId, language, list);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/commands")
    public ResponseEntity<Void> deleteCommands(@PathVariable UUID botUserId, @RequestParam(required = false) String scope,
                                               @RequestParam(required = false) UUID chatId,
                                               @RequestParam(required = false) String language) {
        requireBot(botUserId);
        bots.replaceCommands(botUserId, scope(scope, chatId, botUserId), chatId, language, List.of());
        return ResponseEntity.noContent().build();
    }
}
