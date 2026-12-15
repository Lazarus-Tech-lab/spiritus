package ru.spiritus.media.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** Минимальный маппинг messages: нужен только chatId для проверки SECRET. */
@Entity
@Table(name = "messages")
public class MessageJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    public MessageJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
}
