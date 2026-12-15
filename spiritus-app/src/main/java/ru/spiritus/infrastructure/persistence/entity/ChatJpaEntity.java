package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.ChatType;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "chats")
public class ChatJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ChatType type;

    @Column(length = 255)
    private String title;

    @Column(name = "allow_comments", nullable = false)
    private boolean allowComments;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ChatJpaEntity() {}

    public ChatJpaEntity(UUID id, ChatType type, String title, boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this.id = id; this.type = type; this.title = title; this.allowComments = allowComments;
        this.createdBy = createdBy; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }
    public UUID getId() { return id; }
    public ChatType getType() { return type; }
    public String getTitle() { return title; }
    public boolean isAllowComments() { return allowComments; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
