package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.application.service.PollService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.User;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** #327: опросы и списки задач. */
@RestController
@RequestMapping("/api/chats/{chatId}")
@Tag(name = "Polls")
@SecurityRequirement(name = "bearerAuth")
public class PollController {
    private final PollService polls;
    private final MessageService messageService;
    private final UserService userService;
    private final ApiMapper mapper;

    public PollController(PollService polls, MessageService messageService, UserService userService, ApiMapper mapper) {
        this.polls = polls;
        this.messageService = messageService;
        this.userService = userService;
        this.mapper = mapper;
    }

    @PostMapping("/polls")
    @Operation(summary = "Создать опрос (POLL, 2..12 вариантов) или список задач (CHECKLIST, 1..12 пунктов); текст сообщения — вопрос")
    public ResponseEntity<MessageWebDtos.MessageResponse> create(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                                                 @Valid @RequestBody MessageWebDtos.CreatePollRequest r) {
        var m = polls.create(principal.userId(), chatId, r.kind(), r.question(), r.options(), r.multiple(), r.anonymous(), r.clientNonce());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toMessageResponse(m));
    }

    @PutMapping("/messages/{messageId}/poll/votes")
    @Operation(summary = "Проголосовать: мои варианты (пусто — отозвать голос); один ответ — не больше одного варианта")
    public MessageWebDtos.MessageResponse vote(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                               @PathVariable UUID messageId, @RequestBody MessageWebDtos.PollVoteRequest r) {
        polls.vote(principal.userId(), chatId, messageId, r.optionIds());
        return fresh(principal, chatId, messageId);
    }

    @PostMapping("/messages/{messageId}/poll/options/{optionId}/toggle")
    @Operation(summary = "Отметить/снять пункт списка задач")
    public MessageWebDtos.MessageResponse toggle(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                                 @PathVariable UUID messageId, @PathVariable UUID optionId) {
        polls.toggle(principal.userId(), chatId, messageId, optionId);
        return fresh(principal, chatId, messageId);
    }

    @PostMapping("/messages/{messageId}/poll/close")
    @Operation(summary = "Завершить опрос (только автор)")
    public MessageWebDtos.MessageResponse close(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                                @PathVariable UUID messageId) {
        polls.close(principal.userId(), chatId, messageId);
        return fresh(principal, chatId, messageId);
    }

    @GetMapping("/messages/{messageId}/poll/voters")
    @Operation(summary = "Кто как голосовал (только открытые опросы)")
    public List<MessageWebDtos.PollVotersResponse> voters(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID chatId,
                                                          @PathVariable UUID messageId) {
        Map<UUID, List<UUID>> byOption = polls.voters(principal.userId(), chatId, messageId);
        Map<UUID, UserService.ProfileView> users = userService.getProfileViews(
                byOption.values().stream().flatMap(List::stream).collect(Collectors.toSet()));
        return byOption.entrySet().stream().map(e -> new MessageWebDtos.PollVotersResponse(e.getKey(), e.getValue().stream()
                .map(users::get).filter(java.util.Objects::nonNull)
                .map(v -> new MessageWebDtos.ReactionUserResponse(v.user().getId(), mapper.displayName(v.user()), v.user().getUsername(),
                        mapper.avatarUrl(v.user()), "", v.user().getUpdatedAt()))
                .toList())).toList();
    }

    private MessageWebDtos.MessageResponse fresh(AuthenticatedUser principal, UUID chatId, UUID messageId) {
        PollService.forget(messageId);
        return mapper.toMessageResponse(messageService.getMessage(principal.userId(), chatId, messageId));
    }
}
