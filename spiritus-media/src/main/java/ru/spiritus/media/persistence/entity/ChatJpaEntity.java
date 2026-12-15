package ru.spiritus.media.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.media.domain.ChatType;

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

    public ChatJpaEntity() {}

    public UUID getId() { return id; }
    public ChatType getType() { return type; }
}
