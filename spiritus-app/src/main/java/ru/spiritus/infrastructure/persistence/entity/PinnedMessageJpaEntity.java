package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #7: закреплённое сообщение чата (одно на чат). */
@Entity
@Table(name = "pinned_messages")
public class PinnedMessageJpaEntity {
    @Id
    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "pinned_by", nullable = false)
    private UUID pinnedBy;

    @Column(name = "pinned_at", nullable = false)
    private Instant pinnedAt;

    protected PinnedMessageJpaEntity() {}

    public PinnedMessageJpaEntity(UUID chatId, UUID messageId, UUID pinnedBy, Instant pinnedAt) {
        this.chatId = chatId;
        this.messageId = messageId;
        this.pinnedBy = pinnedBy;
        this.pinnedAt = pinnedAt;
    }

    public UUID getChatId() { return chatId; }
    public UUID getMessageId() { return messageId; }
    public UUID getPinnedBy() { return pinnedBy; }
    public Instant getPinnedAt() { return pinnedAt; }
}
