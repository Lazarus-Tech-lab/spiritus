package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** #84: сессия resumable-загрузки файла частями (чанки копятся во временном файле). */
public class UploadSession {
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";

    private UUID id;
    private UUID userId;
    private String fileName;
    private String contentType;
    private String kind;
    private Integer durationSec;
    private String waveform;
    private long totalSize;
    private long receivedSize;
    private String tempFile;
    private String status;
    private Instant createdAt;
    private Instant updatedAt;

    public UploadSession(UUID id, UUID userId, String fileName, String contentType, String kind, Integer durationSec,
                         String waveform, long totalSize, long receivedSize, String tempFile, String status,
                         Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.contentType = Objects.requireNonNull(contentType, "contentType");
        this.kind = kind;
        this.durationSec = durationSec;
        this.waveform = waveform;
        this.totalSize = totalSize;
        this.receivedSize = receivedSize;
        this.tempFile = Objects.requireNonNull(tempFile, "tempFile");
        this.status = Objects.requireNonNull(status, "status");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static UploadSession create(UUID userId, String fileName, String contentType, String kind,
                                       Integer durationSec, String waveform, long totalSize, String tempFile) {
        Instant now = Instant.now();
        return new UploadSession(UUID.randomUUID(), userId, fileName, contentType, kind, durationSec, waveform,
                totalSize, 0L, tempFile, STATUS_IN_PROGRESS, now, now);
    }

    /** Учесть полученный чанк; смещение должно совпадать с уже принятым объёмом (докачка). */
    public void addChunk(long offset, long length) {
        if (!STATUS_IN_PROGRESS.equals(status)) {
            throw new IllegalStateException("upload session is not in progress");
        }
        if (offset != receivedSize) {
            throw new IllegalArgumentException("offset must be " + receivedSize);
        }
        if (length <= 0 || receivedSize + length > totalSize) {
            throw new IllegalArgumentException("chunk exceeds declared size");
        }
        receivedSize += length;
        updatedAt = Instant.now();
    }

    public boolean isComplete() { return receivedSize >= totalSize; }

    public void complete() {
        status = STATUS_COMPLETED;
        updatedAt = Instant.now();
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
