package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.ContactOverrideJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #333: свои имена и фото для контактов. */
public interface JpaContactOverrideRepository extends JpaRepository<ContactOverrideJpaEntity, UUID> {
    List<ContactOverrideJpaEntity> findByOwnerId(UUID ownerId);
    Optional<ContactOverrideJpaEntity> findByOwnerIdAndTargetId(UUID ownerId, UUID targetId);
}
