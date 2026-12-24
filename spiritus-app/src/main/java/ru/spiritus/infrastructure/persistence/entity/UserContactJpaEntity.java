package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** #504: user_contacts, PK (owner_id, contact_id). */
@Entity
@Table(name = "user_contacts")
@IdClass(UserContactJpaEntity.Key.class)
public class UserContactJpaEntity {
    public record Key(UUID ownerId, UUID contactId) implements Serializable {}

    @Id @Column(name = "owner_id", nullable = false) private UUID ownerId;
    @Id @Column(name = "contact_id", nullable = false) private UUID contactId;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected UserContactJpaEntity() {}

    public UserContactJpaEntity(UUID ownerId, UUID contactId, Instant createdAt) {
        this.ownerId = ownerId; this.contactId = contactId; this.createdAt = createdAt;
    }

    public UUID getOwnerId() { return ownerId; }
    public UUID getContactId() { return contactId; }
    public Instant getCreatedAt() { return createdAt; }
}
