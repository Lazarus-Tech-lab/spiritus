package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.PollJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.PollOptionJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.PollVoteJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #327: опросы. */
public interface JpaPollRepository extends JpaRepository<PollJpaEntity, UUID> {
    Optional<PollJpaEntity> findByMessageId(UUID messageId);
    List<PollJpaEntity> findByMessageIdIn(Collection<UUID> messageIds);
}
