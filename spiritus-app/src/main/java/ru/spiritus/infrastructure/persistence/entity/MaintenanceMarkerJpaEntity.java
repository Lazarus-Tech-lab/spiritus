package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** #511: маркер выполненной разовой фоновой задачи. */
@Entity
@Table(name = "maintenance_markers")
public class MaintenanceMarkerJpaEntity {
    @Id
    @Column(name = "marker_key", nullable = false, length = 64)
    private String markerKey;

    @Column(name = "done_at", nullable = false)
    private Instant doneAt;

    protected MaintenanceMarkerJpaEntity() {}

    public MaintenanceMarkerJpaEntity(String markerKey, Instant doneAt) {
        this.markerKey = markerKey;
        this.doneAt = doneAt;
    }

    public String getMarkerKey() { return markerKey; }
    public Instant getDoneAt() { return doneAt; }
}
