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

    /** #82: описание и аватарка GROUP/CHANNEL (в остальных типах null). */
    @Column(length = 255)
    private String description;

    @Column(name = "avatar_storage_key", length = 500)
    private String avatarStorageKey;

    @Column(name = "allow_comments", nullable = false)
    private boolean allowComments;

    /** #424: режим тем (форум) группы. */
    @Column(name = "is_forum", nullable = false)
    private boolean forum;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** #690: числовой id чата (для GROUP/CHANNEL клиентам отдаётся с отрицательным смещением). */
    @Column(name = "tg_num", unique = true, updatable = false)
    private Long tgNum;

    /** #690: счётчик сообщений чата; растёт только нативным UPDATE в {@code JpaChatRepository.bumpMessageSeq}. */
    @Column(name = "message_seq", insertable = false, updatable = false, columnDefinition = "BIGINT NOT NULL DEFAULT 0")
    private Long messageSeq;

    protected ChatJpaEntity() {}

    public ChatJpaEntity(UUID id, ChatType type, String title, boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this(id, type, title, null, null, allowComments, createdBy, createdAt, updatedAt);
    }

    public ChatJpaEntity(UUID id, ChatType type, String title, String description, String avatarStorageKey,
                         boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this(id, type, title, description, avatarStorageKey, allowComments, false, createdBy, createdAt, updatedAt);
    }

    public ChatJpaEntity(UUID id, ChatType type, String title, String description, String avatarStorageKey,
                         boolean allowComments, boolean forum, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this.forum = forum;
        this.id = id; this.type = type; this.title = title;
        this.description = description; this.avatarStorageKey = avatarStorageKey;
        this.allowComments = allowComments;
        this.createdBy = createdBy; this.createdAt = createdAt; this.updatedAt = updatedAt;
    }
    public Long getTgNum() { return tgNum; }
    public ChatJpaEntity withTgNum(Long tgNum) { this.tgNum = tgNum; return this; }
    public UUID getId() { return id; }
    public ChatType getType() { return type; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public String getAvatarStorageKey() { return avatarStorageKey; }
    public boolean isAllowComments() { return allowComments; }
    public boolean isForum() { return forum; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
