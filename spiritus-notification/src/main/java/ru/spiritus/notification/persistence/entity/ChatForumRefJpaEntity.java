package ru.spiritus.notification.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** #621: только признак форума чата (таблицу chats ведёт spiritus-app). Только чтение. */
@Entity
@Table(name = "chats")
public class ChatForumRefJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "is_forum", nullable = false)
    private boolean forum;

    protected ChatForumRefJpaEntity() {}

    public UUID getId() { return id; }
    public boolean isForum() { return forum; }
}
