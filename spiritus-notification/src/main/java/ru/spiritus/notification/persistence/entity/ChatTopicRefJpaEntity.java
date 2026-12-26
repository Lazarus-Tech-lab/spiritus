package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** #621: тема форума (таблица chat_topics ведёт spiritus-app): нужны id, чат и признак General. Только чтение. */
@Entity
@Table(name = "chat_topics")
public class ChatTopicRefJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "chat_id", nullable = false)
    private UUID chatId;

    @Column(name = "is_general", nullable = false)
    private boolean general;

    protected ChatTopicRefJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public boolean isGeneral() { return general; }
}
