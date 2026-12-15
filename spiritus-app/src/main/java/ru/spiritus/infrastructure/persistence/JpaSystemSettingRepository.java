package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.SystemSettingJpaEntity;

import java.util.Optional;
import java.util.UUID;

public interface JpaSystemSettingRepository extends JpaRepository<SystemSettingJpaEntity, UUID> {
    Optional<SystemSettingJpaEntity> findByKey(String key);
}
