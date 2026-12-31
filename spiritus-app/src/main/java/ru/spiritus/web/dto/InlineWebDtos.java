package ru.spiritus.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/** #700: контракт inline-режима ботов. Пустой ответ (inline выключен, таймаут) — {@code {"results":[]}}. */
public final class InlineWebDtos {
    private InlineWebDtos() {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InlineAnswerResponse(UUID queryId, List<InlineResultResponse> results, String nextOffset,
                                       Integer cacheTime, SwitchPmResponse switchPm) {}

    /**
     * Результат. Общие поля: type (article|photo|gif|document|sticker), id, title?, description?, previewUrl? (путь на
     * нашем сервере), replyMarkup?. По типу: article — message; photo/gif — width?, height?, caption?;
     * document — fileName, mimeType, sizeBytes, caption?; sticker — stickerId.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record InlineResultResponse(String type, String id, String title, String description, String previewUrl,
                                       JsonNode replyMarkup, ArticleMessage message,
                                       Integer width, Integer height, String caption,
                                       String fileName, String mimeType, Long sizeBytes, UUID stickerId) {}

    /** Текст статьи (уже в RichMarkdown) и кнопки под сообщением. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ArticleMessage(String text, JsonNode replyMarkup) {}

    public record SwitchPmResponse(String text, String startParameter) {}

    public record InlineSendRequest(
            @NotNull UUID queryId,
            @NotBlank @Size(max = 64) String resultId,
            @NotNull UUID chatId,
            UUID topicId,
            UUID replyToMessageId) {}

    public record InlineBotResponse(UUID botId, String username, String displayName, String placeholder) {}
}
