package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.UserPhotoJpaEntity;

import java.util.List;
import java.util.UUID;

/** #331: фото профиля. */
public interface JpaUserPhotoRepository extends JpaRepository<UserPhotoJpaEntity, UUID> {
    List<UserPhotoJpaEntity> findByUserIdAndKindOrderByCreatedAtDesc(UUID userId, String kind);
}
