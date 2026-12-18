package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.AttachmentKind;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "attachments")
public class AttachmentJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "message_id")
    private UUID messageId;

    @Column(name = "uploader_id", nullable = false)
    private UUID uploaderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AttachmentKind kind;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(name = "sticker_id")
    private UUID stickerId;

    @Column(name = "sticker_pack_id")
    private UUID stickerPackId;

    @Column(name = "processing_status", nullable = false, length = 16)
    private String processingStatus;

    @Column(name = "processed_storage_key", columnDefinition = "TEXT")
    private String processedStorageKey;

    @Column(name = "processed_content_type", length = 128)
    private String processedContentType;

    @Column(name = "processed_size_bytes")
    private Long processedSizeBytes;

    @Column(name = "thumb_storage_key", columnDefinition = "TEXT")
    private String thumbStorageKey;

    @Column(name = "thumb_content_type", length = 128)
    private String thumbContentType;

    @Column(name = "thumb_size_bytes")
    private Long thumbSizeBytes;

    @Column(name = "storage_key", nullable = false, columnDefinition = "TEXT")
    private String storageKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "waveform", length = 255)
    private String waveform;

    protected AttachmentJpaEntity() {}

    public AttachmentJpaEntity(UUID id, UUID messageId, UUID uploaderId, AttachmentKind kind, String fileName,
                               String contentType, long sizeBytes, Integer durationSec,
                               UUID stickerId, UUID stickerPackId, String processingStatus,
                               String processedStorageKey, String processedContentType, Long processedSizeBytes,
                               String storageKey, Instant createdAt) {
        this.id = id; this.messageId = messageId; this.uploaderId = uploaderId; this.kind = kind; this.fileName = fileName;
        this.contentType = contentType; this.sizeBytes = sizeBytes; this.durationSec = durationSec;
        this.stickerId = stickerId; this.stickerPackId = stickerPackId; this.processingStatus = processingStatus;
        this.processedStorageKey = processedStorageKey; this.processedContentType = processedContentType;
        this.processedSizeBytes = processedSizeBytes; this.storageKey = storageKey; this.createdAt = createdAt;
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
    public String getStorageKey() { return storageKey; }
    public Instant getCreatedAt() { return createdAt; }
    public String getWaveform() { return waveform; }
    public void setWaveform(String waveform) { this.waveform = waveform; }
    public String getThumbStorageKey() { return thumbStorageKey; }
    public void setThumbStorageKey(String v) { this.thumbStorageKey = v; }
    public String getThumbContentType() { return thumbContentType; }
    public void setThumbContentType(String v) { this.thumbContentType = v; }
    public Long getThumbSizeBytes() { return thumbSizeBytes; }
    public void setThumbSizeBytes(Long v) { this.thumbSizeBytes = v; }
}
