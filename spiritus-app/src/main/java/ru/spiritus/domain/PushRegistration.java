package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** PushRegistration: endpoint UnifiedPush-дистрибьютора, привязанный к пользователю (#11). Без Spring/JPA. */
public class PushRegistration {
    private UUID id;
    private UUID userId;
    private String endpoint;
    private String distributor;
    private Instant createdAt;

    public PushRegistration(UUID id, UUID userId, String endpoint, String distributor, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.distributor = distributor;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static PushRegistration create(UUID userId, String endpoint, String distributor) {
        return new PushRegistration(UUID.randomUUID(), userId, endpoint, distributor, Instant.now());
    }

    public UUID getId() { return id; }
    public UUID getUserId() { return userId; }
    public String getEndpoint() { return endpoint; }
    public String getDistributor() { return distributor; }
    public Instant getCreatedAt() { return createdAt; }
}