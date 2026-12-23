package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #405: chat_wallpapers. */
@Entity
@Table(name = "chat_wallpapers")
public class ChatWallpaperJpaEntity {
    @Id
    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String spec;

    @Column(name = "attachment_id")
    private UUID attachmentId;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ChatWallpaperJpaEntity() {}

    public ChatWallpaperJpaEntity(UUID chatId, String spec, UUID attachmentId, UUID updatedBy, Instant updatedAt) {
        this.chatId = chatId; this.spec = spec; this.attachmentId = attachmentId; this.updatedBy = updatedBy; this.updatedAt = updatedAt;
    }

    public UUID getChatId() { return chatId; }
    public String getSpec() { return spec; }
    public UUID getAttachmentId() { return attachmentId; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
