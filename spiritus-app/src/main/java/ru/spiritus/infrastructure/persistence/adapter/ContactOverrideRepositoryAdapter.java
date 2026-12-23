package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ContactOverrideRepository;
import ru.spiritus.domain.ContactOverride;
import ru.spiritus.infrastructure.persistence.JpaContactOverrideRepository;
import ru.spiritus.infrastructure.persistence.entity.ContactOverrideJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #333: адаптер своих имён и фото контактов. */
@Component
public class ContactOverrideRepositoryAdapter implements ContactOverrideRepository {
    private final JpaContactOverrideRepository jpa;

    public ContactOverrideRepositoryAdapter(JpaContactOverrideRepository jpa) { this.jpa = jpa; }

    @Override public List<ContactOverride> findByOwner(UUID ownerId) { return jpa.findByOwnerId(ownerId).stream().map(ContactOverrideRepositoryAdapter::toDomain).toList(); }
    @Override public Optional<ContactOverride> find(UUID ownerId, UUID targetId) { return jpa.findByOwnerIdAndTargetId(ownerId, targetId).map(ContactOverrideRepositoryAdapter::toDomain); }
    @Override public Optional<ContactOverride> findById(UUID id) { return jpa.findById(id).map(ContactOverrideRepositoryAdapter::toDomain); }
    @Override public ContactOverride save(ContactOverride o) {
        return toDomain(jpa.save(new ContactOverrideJpaEntity(o.id(), o.ownerId(), o.targetId(), o.displayName(), o.avatarStorageKey(), o.updatedAt())));
    }
    @Override public void delete(UUID id) { jpa.deleteById(id); }

    private static ContactOverride toDomain(ContactOverrideJpaEntity e) {
        return new ContactOverride(e.getId(), e.getOwnerId(), e.getTargetId(), e.getDisplayName(), e.getAvatarStorageKey(), e.getUpdatedAt());
    }
}
