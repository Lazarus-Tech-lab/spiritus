package ru.spiritus.web.dto;

import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO стикерпаков (dto_sticker_pack_response, dto_create_sticker_pack_request, dto_sticker_response). */
public final class StickerWebDtos {
    private StickerWebDtos() {}

    public record CreateStickerPackRequest(
            @jakarta.validation.constraints.NotBlank @Size(max = 64) String title,
            @Size(max = 512) String description,
            Boolean isPublic,
            /** #319: STICKER (по умолчанию) | EMOJI — свои смайлики. */
            String kind) {}

    /** #482: новый порядок установленных паков одного kind (первый — в начале списка). */
    public record ReorderPacksRequest(@jakarta.validation.constraints.NotNull List<UUID> packIds) {}

    /** #603: новый порядок стикеров своего пака (первый — в начале). */
    public record StickerOrderRequest(@jakarta.validation.constraints.NotNull List<UUID> stickerIds) {}

    public record UpdateStickerPackRequest(
            @Size(max = 64) String title,
            @Size(max = 512) String description,
            UUID previewStickerId,
            Boolean isPublic) {}

    public record StickerPackResponse(
            UUID id,
            UUID ownerId,
            String title,
            String description,
            UUID previewStickerId,
            boolean isPublic,
            Instant createdAt,
            Instant updatedAt,
            long stickerCount,
            boolean installedByMe,
            /** #319: STICKER | EMOJI. */
            String kind) {}

    public record StickerResponse(
            UUID id,
            UUID packId,
            String contentType,
            long sizeBytes,
            Integer width,
            Integer height,
            String emoji,
            Integer sortOrder,
            Instant createdAt,
            /** #457: имя смайлика (обязательно для EMOJI-пака). */
            String name,
            /** #457: все эмодзи, первый основной; emoji = emojis[0]. */
            List<String> emojis,
            List<String> keywords,
            /** #511: ревизия файла (0 по умолчанию, починка анимации ставит 1) — в ключ кэша / ?v=rev. */
            int rev) {}

    /** #457: null = не менять. */
    public record UpdateStickerRequest(String name, List<String> emojis, List<String> keywords) {}

    public record StickerPackDetailResponse(
            StickerPackResponse pack,
            List<StickerResponse> stickers) {}
}
