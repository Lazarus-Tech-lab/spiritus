package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatRestrictionJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #752: ограничения участников. */
public interface JpaChatRestrictionRepository extends JpaRepository<ChatRestrictionJpaEntity, ChatRestrictionJpaEntity.Key> {
    List<ChatRestrictionJpaEntity> findByChatIdIn(Collection<UUID> chatIds);
}
