package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #84: сессия дозагрузки файла частями. */
@Entity
@Table(name = "upload_sessions")
public class UploadSessionJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 128)
    private String contentType;

    @Column(length = 24)
    private String kind;

    @Column(name = "duration_sec")
    private Integer durationSec;

    @Column(length = 255)
    private String waveform;

    @Column(name = "total_size", nullable = false)
    private long totalSize;

    @Column(name = "received_size", nullable = false)
    private long receivedSize;

    @Column(name = "temp_file", nullable = false, length = 512)
    private String tempFile;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected UploadSessionJpaEntity() {}

    public UploadSessionJpaEntity(UUID id, UUID userId, String fileName, String contentType, String kind,
                                  Integer durationSec, String waveform, long totalSize, long receivedSize,
                                  String tempFile, String status, Instant createdAt, Instant updatedAt) {
        this.id = id; this.userId = userId; this.fileName = fileName; this.contentType = contentType;
        this.kind = kind; this.durationSec = durationSec; this.waveform = waveform;
        this.totalSize = totalSize; this.receivedSize = receivedSize; this.tempFile = tempFile;
        this.status = status; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getFileName() { return fileName; }
    public String getContentType() { return contentType; }
    public String getKind() { return kind; }
    public Integer getDurationSec() { return durationSec; }
    public String getWaveform() { return waveform; }
    public long getTotalSize() { return totalSize; }
    public long getReceivedSize() { return receivedSize; }
    public String getTempFile() { return tempFile; }
    public String getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
