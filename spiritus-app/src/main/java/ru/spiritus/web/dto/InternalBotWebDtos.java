package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #714: внутренний API для spiritus-bot-api ({@code /internal/bots/**}), наружу не публикуется. */
public final class InternalBotWebDtos {
    private InternalBotWebDtos() {}

    /** POST /internal/bots/{botUserId}/messages: текст (RichMarkdown), кнопки (JSON-строка) и ответ на сообщение (#696). */
    public record SendRequest(UUID chatId, String text, String replyMarkup, UUID replyToMessageId) {}

    /** PATCH .../messages/{id}: text не нужен при markupOnly; replyMarkup == null — кнопки сняты. */
    public record EditRequest(UUID chatId, String text, String replyMarkup, boolean markupOnly) {}

    /** POST .../typing. */
    public record TypingRequest(UUID chatId) {}

    public record CommandDto(String command, String description) {}

    /** PUT .../commands. */
    public record CommandsRequest(List<CommandDto> commands) {}

    /** chatSeq — номер сообщения в чате (message_id в Bot API); replyMarkup/editedAt — для ответа на правку. */
    public record SendResponse(UUID messageId, UUID chatId, long chatSeq, Instant createdAt,
                               String replyMarkup, Instant editedAt) {}
}
