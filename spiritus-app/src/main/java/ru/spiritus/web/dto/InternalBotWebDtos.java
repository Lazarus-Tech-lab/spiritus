package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #714: внутренний API для spiritus-bot-api ({@code /internal/bots/**}), наружу не публикуется. */
public final class InternalBotWebDtos {
    private InternalBotWebDtos() {}

    /** POST /internal/bots/{botUserId}/messages: текст (RichMarkdown), кнопки (JSON-строка) и ответ на сообщение (#696). */
    public record SendRequest(UUID chatId, String text, String replyMarkup, UUID replyToMessageId,
                              List<UUID> attachmentIds, UUID stickerId) {
        public SendRequest(UUID chatId, String text, String replyMarkup, UUID replyToMessageId) {
            this(chatId, text, replyMarkup, replyToMessageId, null, null);
        }
    }

    /** Файл бота (#735): fileId = id вложения; kind — AttachmentKind. */
    public record FileResponse(UUID fileId, String kind, String fileName, String contentType, long sizeBytes, Integer durationSec) {}

    /** POST .../files/url. */
    public record UrlFileRequest(String url, String kind, Integer durationSec) {}

    /** POST .../messages/forward. */
    public record ForwardRequest(UUID chatId, UUID fromChatId, UUID messageId) {}

    /** POST .../messages/copy: replaceCaption — подставить caption (в т.ч. пустой) вместо исходного текста. */
    public record CopyRequest(UUID chatId, UUID fromChatId, UUID messageId, boolean replaceCaption, String caption,
                              String replyMarkup, UUID replyToMessageId) {}

    /** GET|PUT .../profile: name — display_name бота, description — bots.description, shortDescription — bots.about; null — не менять. */
    public record ProfileDto(String name, String description, String shortDescription) {}

    /** PATCH .../messages/{id}: text не нужен при markupOnly; replyMarkup == null — кнопки сняты. */
    public record EditRequest(UUID chatId, String text, String replyMarkup, boolean markupOnly) {}

    /** POST .../typing. */
    public record TypingRequest(UUID chatId) {}

    public record CommandDto(String command, String description) {}

    /** PUT .../commands. */
    public record CommandsRequest(List<CommandDto> commands) {}

    /** chatSeq — номер сообщения в чате (message_id в Bot API); replyMarkup/editedAt — для ответа на правку. */
    public record SendResponse(UUID messageId, UUID chatId, long chatSeq, Instant createdAt,
                               String replyMarkup, Instant editedAt, List<FileResponse> attachments) {
        public SendResponse(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, String replyMarkup, Instant editedAt) {
            this(messageId, chatId, chatSeq, createdAt, replyMarkup, editedAt, List.of());
        }
    }

    /** #698: участник чата глазами Bot API — статус creator/administrator/member/left. */
    public record MemberDto(UUID userId, String status) {}

    /** #698: число участников чата. */
    public record CountDto(long count) {}

    /** #749: POST .../polls. */
    public record PollRequest(UUID chatId, String question, List<String> options, boolean multiple, boolean anonymous,
                              UUID replyToMessageId) {}

    public record PollOptionDto(String text, long votes) {}

    /** #749: опрос глазами Bot API. */
    public record PollDto(UUID id, String question, boolean multiple, boolean anonymous, boolean closed, long voters,
                          List<PollOptionDto> options) {}

    /** #749: ответ sendPoll — сообщение и опрос. */
    public record PollSendResponse(UUID messageId, UUID chatId, long chatSeq, Instant createdAt, PollDto poll) {}

    /** #749: PUT .../messages/{id}/reaction. */
    public record ReactionRequest(UUID chatId, String emoji) {}
}
