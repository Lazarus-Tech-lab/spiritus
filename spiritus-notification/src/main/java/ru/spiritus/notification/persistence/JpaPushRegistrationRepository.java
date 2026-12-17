package ru.spiritus.notification.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.notification.persistence.entity.PushRegistrationJpaEntity;

import java.util.List;
import java.util.UUID;

public interface JpaPushRegistrationRepository extends JpaRepository<PushRegistrationJpaEntity, UUID> {
    List<PushRegistrationJpaEntity> findByUserIdOrderByCreatedAtAsc(UUID userId);
}