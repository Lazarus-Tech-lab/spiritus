package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.UserContactRepository;
import ru.spiritus.infrastructure.persistence.JpaUserContactRepository;
import ru.spiritus.infrastructure.persistence.entity.UserContactJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #504: адаптер контактов. */
@Component
public class UserContactRepositoryAdapter implements UserContactRepository {
    private final JpaUserContactRepository jpa;

    public UserContactRepositoryAdapter(JpaUserContactRepository jpa) { this.jpa = jpa; }

    @Override public boolean exists(UUID ownerId, UUID contactId) { return jpa.existsById(new UserContactJpaEntity.Key(ownerId, contactId)); }
    @Override public void add(UUID ownerId, UUID contactId) {
        if (!exists(ownerId, contactId)) jpa.save(new UserContactJpaEntity(ownerId, contactId, Instant.now()));
    }
    @Override public void remove(UUID ownerId, UUID contactId) { jpa.deleteByPair(ownerId, contactId); }
    @Override public List<UUID> findContactIds(UUID ownerId) { return jpa.findContactIds(ownerId); }
}
