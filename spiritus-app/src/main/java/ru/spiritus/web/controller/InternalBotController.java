package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.domain.Message;
import ru.spiritus.web.dto.InternalBotWebDtos.SendRequest;
import ru.spiritus.web.dto.InternalBotWebDtos.SendResponse;

import java.util.UUID;

/**
 * #714: внутренний API действий бота (вызывает spiritus-bot-api; доступ — по общему секрету, см. InternalSecretFilter).
 * Права и события — как у обычной отправки: делегируем в {@link MessageService#sendMessage}.
 */
@RestController
@RequestMapping("/internal/bots/{botUserId}")
@Hidden
public class InternalBotController {
    private final MessageService messageService;
    private final BotRepository bots;

    public InternalBotController(MessageService messageService, BotRepository bots) {
        this.messageService = messageService;
        this.bots = bots;
    }

    @PostMapping("/messages")
    public ResponseEntity<SendResponse> send(@PathVariable UUID botUserId, @RequestBody SendRequest request) {
        if (bots.findByUserId(botUserId).isEmpty()) throw ApiException.notFound("bot");
        if (request == null || request.chatId() == null) throw ApiException.validation("chatId is required");
        if (request.text() == null || request.text().isBlank()) throw ApiException.validation("text must not be blank");
        Message m = messageService.sendMessage(botUserId, request.chatId(), request.text(), null, null, null, null);
        return ResponseEntity.status(HttpStatus.CREATED).body(new SendResponse(
                m.getId(), m.getChatId(), m.getChatSeq() == null ? 0L : m.getChatSeq(), m.getCreatedAt()));
    }
}
