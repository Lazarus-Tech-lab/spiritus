package ru.spiritus.domain;

import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

/** Domain: Attachment. Стикер-снапшот (stickerId/stickerPackId) и статус медиа-обработки. Без Spring/JPA. */
public class Attachment {
    public static final String STATUS_QUEUED = "QUEUED";
    public static final String STATUS_PROCESSING = "PROCESSING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_SKIPPED = "SKIPPED";
    /** Максимум точек формы волны голосового (байт до base64). */
    public static final int WAVEFORM_MAX_POINTS = 100;

    private UUID id;
    private UUID messageId;
    private UUID uploaderId;
    private AttachmentKind kind;
    private String fileName;
    private String contentType;
    private long sizeBytes;
    private Integer durationSec;
    private UUID stickerId;
    private UUID stickerPackId;
    private String processingStatus;
    private String processedStorageKey;
    private String processedContentType;
    private Long processedSizeBytes;
    /** #84: миниатюра изображения (~320 px); preview лежит в processed-полях. */
    private String thumbStorageKey;
    private String thumbContentType;
    private Long thumbSizeBytes;
    private String storageKey;
    private Instant createdAt;
    /** Форма волны голосового: base64 от ≤100 байт (0..255 — громкость), рисуется в пузыре. */
    private String waveform;

    public Attachment(UUID id, UUID messageId, UUID uploaderId, AttachmentKind kind, String fileName,
                      String contentType, long sizeBytes, Integer durationSec,
                      UUID stickerId, UUID stickerPackId, String processingStatus,
                      String processedStorageKey, String processedContentType, Long processedSizeBytes,
                      String storageKey, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.messageId = messageId;
        this.uploaderId = Objects.requireNonNull(uploaderId, "uploaderId");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.fileName = User.requireNonBlank(fileName, "fileName");
        this.contentType = User.requireNonBlank(contentType, "contentType");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must be >= 0");
        }
        this.sizeBytes = sizeBytes;
        if (kind == AttachmentKind.VOICE || kind == AttachmentKind.VIDEO_MESSAGE) {
            if (durationSec == null || durationSec < 1) {
                throw new IllegalArgumentException("durationSec is required and must be >= 1 for VOICE/VIDEO_MESSAGE");
            }
            // Голосовое без лимита по времени; кружок ограничен (клиент пишет до 180 с).
            if (kind == AttachmentKind.VIDEO_MESSAGE && durationSec > 180) {
                throw new IllegalArgumentException("durationSec must be <= 180 for VIDEO_MESSAGE");
            }
            this.durationSec = durationSec;
        } else {
            this.durationSec = null;
        }
        this.stickerId = stickerId;
        this.stickerPackId = stickerPackId;
        this.processingStatus = processingStatus == null ? STATUS_QUEUED : processingStatus;
        this.processedStorageKey = processedStorageKey;
        this.processedContentType = processedContentType;
        this.processedSizeBytes = processedSizeBytes;
        this.storageKey = User.requireNonBlank(storageKey, "storageKey");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static Attachment createUnattached(UUID uploaderId, AttachmentKind kind, String fileName,
                                               String contentType, long sizeBytes, Integer durationSec, String storageKey) {
        return new Attachment(UUID.randomUUID(), null, uploaderId, kind, fileName, contentType, sizeBytes, durationSec,
                null, null, STATUS_QUEUED, null, null, null, storageKey, Instant.now());
    }

    /** Снапшот отправленного стикера: метаданные новые, файл тот же (storageKey стикера). */
    public static Attachment createStickerSnapshot(UUID uploaderId, UUID messageId, UUID stickerId, UUID stickerPackId,
                                                   String contentType, long sizeBytes, String storageKey) {
        // Расширение по типу: новые стикеры — WebP-картинки, старые (до фикса прозрачности) — WebM.
        String ext = contentType != null && contentType.contains("webp") ? "webp"
                : contentType != null && contentType.contains("png") ? "png" : "webm";
        return new Attachment(UUID.randomUUID(), messageId, uploaderId, AttachmentKind.STICKER,
                "sticker-" + stickerId + "." + ext, contentType, sizeBytes, null,
                stickerId, stickerPackId, STATUS_SKIPPED, null, null, null, storageKey, Instant.now());
    }

    /** Копия метаданных для пересылки: новый id/messageId, тот же storageKey и стикер-снапшот. */
    public Attachment copyForMessage(UUID newMessageId) {
        return copyFor(uploaderId, newMessageId);
    }

    /** #735: копия файла для другого загрузчика (бот отправляет по file_id); messageId == null — не привязана. */
    public Attachment copyFor(UUID newUploaderId, UUID newMessageId) {
        Attachment copy = new Attachment(UUID.randomUUID(), newMessageId, newUploaderId, kind, fileName,
                contentType, sizeBytes, durationSec, stickerId, stickerPackId, STATUS_SKIPPED,
                null, null, null, storageKey, Instant.now());
        copy.waveform = waveform;
        return copy;
    }

    /** #750: переставить метку времени, чтобы порядок вложений (сортировка по createdAt) был заданным. */
    public void restamp(Instant createdAt) { this.createdAt = Objects.requireNonNull(createdAt, "createdAt"); }

    /** Форма волны допустима только у VOICE: base64, 1..100 байт. null/пусто — без волны. */
    public void setWaveform(String waveform) {
        if (waveform == null || waveform.isBlank()) {
            this.waveform = null;
            return;
        }
        if (kind != AttachmentKind.VOICE) {
            throw new IllegalArgumentException("waveform is allowed only for VOICE");
        }
        byte[] points;
        try {
            points = Base64.getDecoder().decode(waveform.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("waveform must be base64");
        }
        if (points.length == 0 || points.length > WAVEFORM_MAX_POINTS) {
            throw new IllegalArgumentException("waveform must have 1.." + WAVEFORM_MAX_POINTS + " points");
        }
        this.waveform = Base64.getEncoder().encodeToString(points);
    }

    public String getWaveform() { return waveform; }

    public void attachTo(UUID messageId) {
        this.messageId = Objects.requireNonNull(messageId, "messageId");
    }

    public void setProcessingStatus(String processingStatus) {
        this.processingStatus = Objects.requireNonNull(processingStatus, "processingStatus");
    }

    public boolean isAttached() { return messageId != null; }
    public boolean hasProcessedVariant() {
        return STATUS_DONE.equals(processingStatus) && processedStorageKey != null;
    }

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public UUID getUploaderId() { return uploaderId; }
    public AttachmentKind getKind() { return kind; }
    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public long getSizeBytes() { return sizeBytes; }
    public Integer getDurationSec() { return durationSec; }
    public UUID getStickerId() { return stickerId; }
    public UUID getStickerPackId() { return stickerPackId; }
    public String getProcessingStatus() { return processingStatus; }
    public String getProcessedStorageKey() { return processedStorageKey; }
    public String getProcessedContentType() { return processedContentType; }
    public Long getProcessedSizeBytes() { return processedSizeBytes; }
    public String getThumbStorageKey() { return thumbStorageKey; }
    public void setThumbStorageKey(String thumbStorageKey) { this.thumbStorageKey = thumbStorageKey; }
    public String getThumbContentType() { return thumbContentType; }
    public void setThumbContentType(String thumbContentType) { this.thumbContentType = thumbContentType; }
    public Long getThumbSizeBytes() { return thumbSizeBytes; }
    public void setThumbSizeBytes(Long thumbSizeBytes) { this.thumbSizeBytes = thumbSizeBytes; }
    public boolean hasThumb() { return thumbStorageKey != null; }
    public String getStorageKey() { return storageKey; }
    public Instant getCreatedAt() { return createdAt; }
}
