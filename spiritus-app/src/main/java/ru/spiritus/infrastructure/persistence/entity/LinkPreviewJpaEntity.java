package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** Превью ссылки сообщения (#19): таблица message_link_previews (V20261224_6). */
@Entity
@Table(name = "message_link_previews")
public class LinkPreviewJpaEntity {
    @Id
    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String url;

    @Column(columnDefinition = "TEXT")
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(name = "site_name", length = 256)
    private String siteName;

    @Column(name = "image_storage_key", length = 512)
    private String imageStorageKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected LinkPreviewJpaEntity() {}

    public LinkPreviewJpaEntity(UUID messageId, String url, String title, String description, String siteName,
                                String imageStorageKey, Instant createdAt) {
        this.messageId = messageId; this.url = url; this.title = title; this.description = description;
        this.siteName = siteName; this.imageStorageKey = imageStorageKey; this.createdAt = createdAt;
    }

    public UUID getMessageId() { return messageId; }
    public String getUrl() { return url; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getSiteName() { return siteName; }
    public String getImageStorageKey() { return imageStorageKey; }
    public Instant getCreatedAt() { return createdAt; }
}
