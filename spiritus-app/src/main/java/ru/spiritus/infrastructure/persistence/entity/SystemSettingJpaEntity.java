package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "system_settings")
public class SystemSettingJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "\"key\"", nullable = false, unique = true, length = 64)
    private String key;

    @Column(name = "max_upload_size_mb", nullable = false)
    private Integer maxUploadSizeMb;

    @Column(name = "updated_by")
    private UUID updatedBy;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "bots_creation_enabled", nullable = false)
    private boolean botsCreationEnabled = true;

    public boolean isBotsCreationEnabled() { return botsCreationEnabled; }
    public SystemSettingJpaEntity withBotsCreationEnabled(boolean v) { this.botsCreationEnabled = v; return this; }

    protected SystemSettingJpaEntity() {}

    public SystemSettingJpaEntity(UUID id, String key, Integer maxUploadSizeMb, UUID updatedBy, Instant updatedAt) {
        this.id = id; this.key = key; this.maxUploadSizeMb = maxUploadSizeMb;
        this.updatedBy = updatedBy; this.updatedAt = updatedAt;
    }
    public UUID getId() { return id; }
    public String getKey() { return key; }
    public Integer getMaxUploadSizeMb() { return maxUploadSizeMb; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
