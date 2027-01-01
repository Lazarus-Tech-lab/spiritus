package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.UUID;

/** #714: внутренний API для spiritus-bot-api ({@code /internal/bots/**}), наружу не публикуется. */
public final class InternalBotWebDtos {
    private InternalBotWebDtos() {}

    /** POST /internal/bots/{botUserId}/messages: только текст. */
    public record SendRequest(UUID chatId, String text) {}

    /** chatSeq — номер сообщения в чате (message_id в Bot API). */
    public record SendResponse(UUID messageId, UUID chatId, long chatSeq, Instant createdAt) {}
}
