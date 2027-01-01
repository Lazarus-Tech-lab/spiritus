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
import ru.spiritus.domain.BotCommand;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;
import ru.spiritus.web.dto.InternalBotWebDtos.CommandDto;
import ru.spiritus.web.dto.InternalBotWebDtos.CommandsRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.EditRequest;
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

    public InternalBotController(MessageService messageService, BotRepository bots, UserRepository users,
                                 BotActionPolicy policy, ChatRepository chats) {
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

    private static SendResponse toResponse(Message m) {
        return new SendResponse(m.getId(), m.getChatId(), m.getChatSeq() == null ? 0L : m.getChatSeq(),
                m.getCreatedAt(), m.getReplyMarkup(), m.getEditedAt());
    }

    @PostMapping("/messages")
    public ResponseEntity<SendResponse> send(@PathVariable UUID botUserId, @RequestBody SendRequest request) {
        requireBot(botUserId);
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        if (request.text() == null || request.text().isBlank()) throw ApiException.validation("text must not be blank");
        policy.checkSend(botUserId, request.chatId());
        Message m = messageService.sendMessage(botUserId, request.chatId(), request.text(), null, null, null, null,
                request.replyToMessageId(), null, null, null, null, null, request.replyMarkup());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(m));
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
