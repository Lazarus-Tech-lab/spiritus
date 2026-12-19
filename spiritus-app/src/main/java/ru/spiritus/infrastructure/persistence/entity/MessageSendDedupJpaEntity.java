package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/**
 * #31: ключ идемпотентности отправки (sender, chat, clientNonce) → созданное сообщение.
 * Клиентская очередь повторяет отправку с тем же clientNonce — дубль не создаётся.
 */
@Entity
@Table(name = "message_send_dedup",
        uniqueConstraints = @UniqueConstraint(name = "uq_message_send_dedup",
                columnNames = {"sender_id", "chat_id", "client_nonce"}))
public class MessageSendDedupJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "sender_id", nullable = false)
    private UUID senderId;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "client_nonce", nullable = false, columnDefinition = "TEXT")
    private String clientNonce;

    @Column(name = "message_id", nullable = false)
    private UUID messageId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected MessageSendDedupJpaEntity() {}

    public MessageSendDedupJpaEntity(UUID id, UUID senderId, UUID chatId, String clientNonce,
                                     UUID messageId, Instant createdAt) {
        this.id = id;
        this.senderId = senderId;
        this.chatId = chatId;
        this.clientNonce = clientNonce;
        this.messageId = messageId;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getSenderId() { return senderId; }
    public UUID getChatId() { return chatId; }
    public String getClientNonce() { return clientNonce; }
    public UUID getMessageId() { return messageId; }
    public Instant getCreatedAt() { return createdAt; }
}
