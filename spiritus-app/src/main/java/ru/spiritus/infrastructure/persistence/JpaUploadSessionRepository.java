package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.UploadSessionJpaEntity;

import java.util.UUID;

/** #84: сессии дозагрузки файлов частями. */
public interface JpaUploadSessionRepository extends JpaRepository<UploadSessionJpaEntity, UUID> {
}
