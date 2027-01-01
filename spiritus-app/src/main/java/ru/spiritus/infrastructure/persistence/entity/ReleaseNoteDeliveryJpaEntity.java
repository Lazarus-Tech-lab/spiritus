package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "release_note_deliveries")
@IdClass(ReleaseNoteDeliveryJpaEntity.Key.class)
public class ReleaseNoteDeliveryJpaEntity {
    @Id @Column(name = "user_id", nullable = false)
    private UUID userId;
    @Id @Column(nullable = false, length = 16)
    private String platform;
    @Id @Column(nullable = false, length = 32)
    private String version;
    @Column(name = "delivered_at", nullable = false)
    private Instant deliveredAt;

    protected ReleaseNoteDeliveryJpaEntity() {}

    public ReleaseNoteDeliveryJpaEntity(UUID userId, String platform, String version, Instant deliveredAt) {
        this.userId = userId; this.platform = platform; this.version = version; this.deliveredAt = deliveredAt;
    }

    public static class Key implements Serializable {
        private UUID userId;
        private String platform;
        private String version;
        public Key() {}
        public Key(UUID userId, String platform, String version) {
            this.userId = userId; this.platform = platform; this.version = version;
        }
        @Override public boolean equals(Object o) {
            return o instanceof Key k && Objects.equals(userId, k.userId) && Objects.equals(platform, k.platform)
                    && Objects.equals(version, k.version);
        }
        @Override public int hashCode() { return Objects.hash(userId, platform, version); }
    }
}
