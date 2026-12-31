package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "system_announcements")
public class SystemAnnouncementJpaEntity {
    @Id
    @Column(name = "\"key\"", nullable = false, length = 128)
    private String key;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String text;

    @Column(name = "created_by")
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected SystemAnnouncementJpaEntity() {}

    public SystemAnnouncementJpaEntity(String key, String text, UUID createdBy, Instant createdAt) {
        this.key = key; this.text = text; this.createdBy = createdBy; this.createdAt = createdAt;
    }
    public String getKey() { return key; }
}
