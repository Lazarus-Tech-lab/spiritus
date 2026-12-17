package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "push_registrations")
public class PushRegistrationJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, columnDefinition = "text")
    private String endpoint;

    @Column(length = 128)
    private String distributor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected PushRegistrationJpaEntity() {}

    public PushRegistrationJpaEntity(UUID id, UUID userId, String endpoint, String distributor, Instant createdAt) {
        this.id = id; this.userId = userId; this.endpoint = endpoint;
        this.distributor = distributor; this.createdAt = createdAt;
    }
    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getEndpoint() { return endpoint; }
    public String getDistributor() { return distributor; }
    public Instant getCreatedAt() { return createdAt; }
}