package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.UserPhotoRepository;
import ru.spiritus.domain.UserPhoto;
import ru.spiritus.infrastructure.persistence.JpaUserPhotoRepository;
import ru.spiritus.infrastructure.persistence.entity.UserPhotoJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #331: адаптер фото профиля. */
@Component
public class UserPhotoRepositoryAdapter implements UserPhotoRepository {
    private final JpaUserPhotoRepository jpa;

    public UserPhotoRepositoryAdapter(JpaUserPhotoRepository jpa) { this.jpa = jpa; }

    @Override public List<UserPhoto> findByUser(UUID userId, String kind) {
        return jpa.findByUserIdAndKindOrderByCreatedAtDesc(userId, kind).stream().map(UserPhotoRepositoryAdapter::toDomain).toList();
    }

    @Override public Optional<UserPhoto> findById(UUID id) { return jpa.findById(id).map(UserPhotoRepositoryAdapter::toDomain); }

    @Override public UserPhoto save(UserPhoto p) {
        return toDomain(jpa.save(new UserPhotoJpaEntity(p.getId(), p.getUserId(), p.getKind(), p.getStorageKey(), p.getCreatedAt())));
    }

    @Override public void delete(UUID id) { jpa.deleteById(id); }

    private static UserPhoto toDomain(UserPhotoJpaEntity e) {
        return new UserPhoto(e.getId(), e.getUserId(), e.getKind(), e.getStorageKey(), e.getCreatedAt());
    }
}
