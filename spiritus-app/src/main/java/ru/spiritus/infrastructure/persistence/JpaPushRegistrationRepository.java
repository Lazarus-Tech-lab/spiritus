package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.PushRegistrationJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaPushRegistrationRepository extends JpaRepository<PushRegistrationJpaEntity, UUID> {
    List<PushRegistrationJpaEntity> findByUserIdOrderByCreatedAtAsc(UUID userId);
    Optional<PushRegistrationJpaEntity> findByUserIdAndEndpoint(UUID userId, String endpoint);
    long countByUserId(UUID userId);
    void deleteByIdAndUserId(UUID id, UUID userId);
}