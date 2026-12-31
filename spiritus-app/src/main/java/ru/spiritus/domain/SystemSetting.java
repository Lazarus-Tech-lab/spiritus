package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** SystemSetting: singleton-строка настроек платформы. Без Spring/JPA. */
public class SystemSetting {
    public static final String PLATFORM_KEY = "platform";
    /** Лимит одного файла (вложения/аватарки/стикеры), МБ. Большие файлы клиент грузит чанками. */
    public static final int DEFAULT_MAX_UPLOAD_SIZE_MB = 4096;

    private UUID id;
    private String key;
    private Integer maxUploadSizeMb;
    private UUID updatedBy;
    private Instant updatedAt;

    public SystemSetting(UUID id, String key, Integer maxUploadSizeMb, UUID updatedBy, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.key = User.requireNonBlank(key, "key");
        this.maxUploadSizeMb = Objects.requireNonNull(maxUploadSizeMb, "maxUploadSizeMb");
        this.updatedBy = updatedBy;
        this.updatedAt = updatedAt;
    }

    /** #694: можно ли создавать ботов через @botfather. */
    private boolean botsCreationEnabled = true;

    public boolean isBotsCreationEnabled() { return botsCreationEnabled; }
    public SystemSetting withBotsCreationEnabled(boolean v) { this.botsCreationEnabled = v; return this; }

    public void updateBotsCreationEnabled(boolean enabled, UUID updatedBy, Instant now) {
        this.botsCreationEnabled = enabled;
        this.updatedBy = updatedBy;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public static SystemSetting createDefault() {
        return new SystemSetting(UUID.randomUUID(), PLATFORM_KEY, DEFAULT_MAX_UPLOAD_SIZE_MB, null, null);
    }

    public void updateMaxUploadSizeMb(int newLimitMb, UUID updatedBy, Instant now) {
        this.maxUploadSizeMb = newLimitMb;
        this.updatedBy = updatedBy;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public UUID getId() { return id; }
    public String getKey() { return key; }
    public Integer getMaxUploadSizeMb() { return maxUploadSizeMb; }
    public UUID getUpdatedBy() { return updatedBy; }
    public Instant getUpdatedAt() { return updatedAt; }
}
