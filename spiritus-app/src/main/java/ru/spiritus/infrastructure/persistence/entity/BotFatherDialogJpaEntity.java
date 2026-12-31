package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #694: диалог с @botfather. */
@Entity
@Table(name = "botfather_dialogs")
public class BotFatherDialogJpaEntity {
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Column(nullable = false, length = 32)
    private String state;
    @Column(name = "bot_user_id")
    private UUID botUserId;
    @Column(length = 256)
    private String data;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected BotFatherDialogJpaEntity() {}

    public BotFatherDialogJpaEntity(UUID userId, String state, UUID botUserId, String data, Instant updatedAt) {
        this.userId = userId; this.state = state; this.botUserId = botUserId; this.data = data; this.updatedAt = updatedAt;
    }
    public UUID getUserId() { return userId; }
    public String getState() { return state; }
    public UUID getBotUserId() { return botUserId; }
    public String getData() { return data; }
    public Instant getUpdatedAt() { return updatedAt; }
}
