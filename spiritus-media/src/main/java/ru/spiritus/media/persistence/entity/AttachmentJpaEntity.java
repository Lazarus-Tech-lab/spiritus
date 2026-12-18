package ru.spiritus.media.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.media.domain.AttachmentKind;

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

    public AttachmentJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public AttachmentKind getKind() { return kind; }
    public String getProcessingStatus() { return processingStatus; }
    public void setProcessingStatus(String processingStatus) { this.processingStatus = processingStatus; }
    public String getProcessedStorageKey() { return processedStorageKey; }
    public void setProcessedStorageKey(String v) { this.processedStorageKey = v; }
    public String getProcessedContentType() { return processedContentType; }
    public void setProcessedContentType(String v) { this.processedContentType = v; }
    public Long getProcessedSizeBytes() { return processedSizeBytes; }
    public void setProcessedSizeBytes(Long v) { this.processedSizeBytes = v; }
    public String getStorageKey() { return storageKey; }
    public String getThumbStorageKey() { return thumbStorageKey; }
    public void setThumbStorageKey(String v) { this.thumbStorageKey = v; }
    public String getThumbContentType() { return thumbContentType; }
    public Long getThumbSizeBytes() { return thumbSizeBytes; }
    public void setThumbContentType(String v) { this.thumbContentType = v; }
    public void setThumbSizeBytes(Long v) { this.thumbSizeBytes = v; }
}
