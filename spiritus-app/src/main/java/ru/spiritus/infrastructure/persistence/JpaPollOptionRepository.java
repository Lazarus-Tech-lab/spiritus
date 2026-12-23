package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.PollOptionJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.PollVoteJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #327: варианты опросов. */
public interface JpaPollOptionRepository extends JpaRepository<PollOptionJpaEntity, UUID> {
    List<PollOptionJpaEntity> findByPollIdInOrderByPositionAsc(Collection<UUID> pollIds);
}
