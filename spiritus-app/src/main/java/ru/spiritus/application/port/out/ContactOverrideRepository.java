package ru.spiritus.application.port.out;

import ru.spiritus.domain.ContactOverride;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #333: свои имена и фото для контактов. */
public interface ContactOverrideRepository {
    List<ContactOverride> findByOwner(UUID ownerId);
    Optional<ContactOverride> find(UUID ownerId, UUID targetId);
    Optional<ContactOverride> findById(UUID id);
    ContactOverride save(ContactOverride o);
    void delete(UUID id);
}
