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
            String waveform,
            /** #351: голосовое/кружок прослушано мной; прослушано кем-то кроме отправителя (null — не голосовое). */
            Boolean listenedByMe,
            Boolean listened,
            /** #371: расшифровка голосового/кружка (null — не запрашивали). */
            TranscriptionResponse transcription) {}

    /** #371: status — PENDING | DONE | FAILED; text — при DONE. */
    public record TranscriptionResponse(String status, String text) {}

    /** #84: старт resumable-загрузки (те же поля, что у multipart-загрузки). */
    public record StartUploadRequest(
            String fileName,
            String contentType,
            long sizeBytes,
            String kind,
            Integer durationSec,
            String waveform) {}

    /** #84: состояние дозагрузки; receivedSize — смещение, с которого продолжать. */
    public record UploadStatusResponse(
            UUID uploadId,
            long receivedSize,
            long totalSize,
            String status) {}
}
