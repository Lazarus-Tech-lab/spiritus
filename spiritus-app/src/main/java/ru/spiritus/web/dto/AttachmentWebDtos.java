package ru.spiritus.web.dto;

import java.time.Instant;
import java.util.UUID;

/** DTO вложения v3 (dto_attachment_response): storageKey/processedStorageKey не отдаются клиенту. */
public final class AttachmentWebDtos {
    private AttachmentWebDtos() {}

    public record AttachmentResponse(
            UUID id,
            UUID messageId,
            UUID uploaderId,
            String kind,
            String fileName,
            String contentType,
            long sizeBytes,
            Integer durationSec,
            UUID stickerId,
            UUID stickerPackId,
            String processingStatus,
            String processedContentType,
            Long processedSizeBytes,
            Instant createdAt,
            String waveform) {}
}
