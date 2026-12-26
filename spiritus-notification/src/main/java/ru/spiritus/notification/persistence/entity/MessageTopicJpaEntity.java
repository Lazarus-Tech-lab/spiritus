package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** #621: только topic_id сообщения (таблица messages ведёт spiritus-app); NULL = General. Только чтение. */
@Entity
@Table(name = "messages")
public class MessageTopicJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "topic_id")
    private UUID topicId;

    protected MessageTopicJpaEntity() {}

    public UUID getId() { return id; }
    public UUID getTopicId() { return topicId; }
}
