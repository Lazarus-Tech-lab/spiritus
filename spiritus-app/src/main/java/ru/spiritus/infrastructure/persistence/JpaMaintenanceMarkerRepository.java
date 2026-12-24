package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.MaintenanceMarkerJpaEntity;

public interface JpaMaintenanceMarkerRepository extends JpaRepository<MaintenanceMarkerJpaEntity, String> {
}
