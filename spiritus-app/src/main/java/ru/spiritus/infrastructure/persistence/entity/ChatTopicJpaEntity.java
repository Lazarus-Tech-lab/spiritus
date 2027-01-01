package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #424: тема форума-группы. */
@Entity
@Table(name = "chat_topics")
public class ChatTopicJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(nullable = false, length = 128)
    private String title;

    @Column(name = "icon_color")
    private Integer iconColor;

    @Column(name = "icon_emoji", length = 32)
    private String iconEmoji;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Column(name = "is_general", nullable = false)
    private boolean general;

    @Column(name = "last_message_at")
    private Instant lastMessageAt;

    /** Мягкое удаление темы: сообщения остаются с topic_id, но скрыты из ленты. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** #750: номер темы внутри чата (General = 1). */
    @Column(name = "thread_num", nullable = false)
    private long threadNum;

    protected ChatTopicJpaEntity() {}

    public ChatTopicJpaEntity(UUID id, UUID chatId, String title, Integer iconColor, String iconEmoji, UUID createdBy,
                              Instant createdAt, Instant closedAt, boolean general, Instant lastMessageAt, long threadNum) {
        this.threadNum = threadNum;
        this.id = id; this.chatId = chatId; this.title = title; this.iconColor = iconColor; this.iconEmoji = iconEmoji;
        this.createdBy = createdBy; this.createdAt = createdAt; this.closedAt = closedAt; this.general = general;
        this.lastMessageAt = lastMessageAt;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public String getTitle() { return title; }
    public Integer getIconColor() { return iconColor; }
    public String getIconEmoji() { return iconEmoji; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getClosedAt() { return closedAt; }
    public boolean isGeneral() { return general; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public long getThreadNum() { return threadNum; }
    public Instant getDeletedAt() { return deletedAt; }
    public void markDeleted(Instant at) { this.deletedAt = at; }
}
