package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.BotCommandService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.MessageWebDtos;

import java.util.List;
import java.util.UUID;

/** #690: подсказки команд ботов чата. */
@RestController
@RequestMapping("/api/chats/{chatId}/bot-commands")
@Tag(name = "Bots")
@SecurityRequirement(name = "bearerAuth")
public class BotController {
    private final BotCommandService commands;

    public BotController(BotCommandService commands) { this.commands = commands; }

    @GetMapping
    @Operation(summary = "Команды ботов-участников чата (scope default + этого чата); язык — из Accept-Language, иначе команды без языка")
    public List<MessageWebDtos.BotCommandResponse> list(@AuthenticationPrincipal AuthenticatedUser principal,
                                                        @PathVariable UUID chatId,
                                                        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return commands.listForChat(principal.userId(), chatId, acceptLanguage).stream()
                .map(c -> new MessageWebDtos.BotCommandResponse(c.botUserId(), c.botUsername(), c.command(), c.description()))
                .toList();
    }
}
