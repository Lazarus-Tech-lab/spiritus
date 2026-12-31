package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.application.service.InlineResultNormalizer;
import ru.spiritus.application.service.InlineService;
import ru.spiritus.domain.Message;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.InlineWebDtos;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** #700: inline-режим ботов — запрос результатов, отправка выбранного, превью, данные бота. */
@RestController
@RequestMapping("/api/inline")
@Tag(name = "Inline")
@SecurityRequirement(name = "bearerAuth")
public class InlineController {
    private final InlineService inline;
    private final ApiMapper mapper;

    public InlineController(InlineService inline, ApiMapper mapper) {
        this.inline = inline;
        this.mapper = mapper;
    }

    @GetMapping
    @Operation(summary = "#700: результаты inline-запроса «@bot q»; ответ бота или {results:[]} через 10 с (асинхронно)")
    public CompletableFuture<InlineWebDtos.InlineAnswerResponse> query(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam String botUsername,
            @RequestParam(required = false, defaultValue = "") String q,
            @RequestParam(required = false, defaultValue = "") String offset,
            @RequestParam(required = false) UUID chatId) {
        return inline.query(principal.userId(), botUsername, q, offset, chatId).thenApply(InlineController::toResponse);
    }

    @PostMapping("/send")
    @Operation(summary = "#700: отправить выбранный результат (сообщение с viaBot)")
    public ResponseEntity<MessageWebDtos.MessageResponse> send(@AuthenticationPrincipal AuthenticatedUser principal,
                                                               @Valid @RequestBody InlineWebDtos.InlineSendRequest request) {
        Message message = inline.send(principal.userId(), request.queryId(), request.resultId(), request.chatId(),
                request.topicId(), request.replyToMessageId());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toMessageResponse(message));
    }

    @GetMapping("/{queryId}/results/{resultId}/preview")
    @Operation(summary = "#700: превью результата (только по живому queryId)")
    public ResponseEntity<InputStreamResource> preview(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID queryId, @PathVariable String resultId) {
        AttachmentService.AttachmentContent c = inline.preview(principal.userId(), queryId, resultId);
        MediaType type;
        try {
            type = MediaType.parseMediaType(c.contentType());
        } catch (RuntimeException e) {
            type = MediaType.APPLICATION_OCTET_STREAM;
        }
        return ResponseEntity.ok().contentType(type).contentLength(c.sizeBytes())
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(new InputStreamResource(c.input()));
    }

    @GetMapping("/bot")
    @Operation(summary = "#700: данные inline-бота (подсказка в поле ввода); бот без inline — 404")
    public InlineWebDtos.InlineBotResponse bot(@RequestParam String username) {
        InlineService.BotInfo b = inline.botInfo(username);
        return new InlineWebDtos.InlineBotResponse(b.botId(), b.username(), b.displayName(), b.placeholder());
    }

    static InlineWebDtos.InlineAnswerResponse toResponse(InlineService.Answer a) {
        List<InlineWebDtos.InlineResultResponse> results = a.results().stream()
                .map(r -> toResult(a.queryId(), r)).toList();
        InlineWebDtos.SwitchPmResponse pm = a.switchPm() == null ? null
                : new InlineWebDtos.SwitchPmResponse(a.switchPm().text(), a.switchPm().startParameter());
        return new InlineWebDtos.InlineAnswerResponse(a.queryId(), results, a.nextOffset(), a.cacheTime(), pm);
    }

    private static InlineWebDtos.InlineResultResponse toResult(UUID queryId, InlineResultNormalizer.Result r) {
        String preview = queryId != null && r.hasPreview()
                ? "/api/inline/" + queryId + "/results/" + java.net.URLEncoder.encode(r.id(), java.nio.charset.StandardCharsets.UTF_8)
                        .replace("+", "%20") + "/preview"
                : null;
        InlineWebDtos.ArticleMessage message = r.text() == null ? null
                : new InlineWebDtos.ArticleMessage(r.text(), r.messageReplyMarkup());
        return new InlineWebDtos.InlineResultResponse(r.type(), r.id(), r.title(), r.description(), preview,
                r.replyMarkup(), message, r.width(), r.height(), r.caption(), r.fileName(), r.mimeType(),
                r.sizeBytes(), r.stickerId());
    }
}
