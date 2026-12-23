package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #371: voice_transcriptions. */
@Entity
@Table(name = "voice_transcriptions")
public class VoiceTranscriptionJpaEntity {
    @Id @Column(name = "attachment_id", nullable = false) private UUID attachmentId;
    @Column(nullable = false, length = 16) private String status;
    @Column(columnDefinition = "TEXT") private String text;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;

    protected VoiceTranscriptionJpaEntity() {}

    public VoiceTranscriptionJpaEntity(UUID attachmentId, String status, String text, Instant updatedAt) {
        this.attachmentId = attachmentId; this.status = status; this.text = text; this.updatedAt = updatedAt;
    }

    public UUID getAttachmentId() { return attachmentId; }
    public String getStatus() { return status; }
    public String getText() { return text; }
    public Instant getUpdatedAt() { return updatedAt; }
}
