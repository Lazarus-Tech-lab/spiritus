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

/** #327: голоса. */
public interface JpaPollVoteRepository extends JpaRepository<PollVoteJpaEntity, UUID> {
    @Query("select v.optionId, count(v) from PollVoteJpaEntity v where v.pollId in :polls group by v.optionId")
    List<Object[]> countByOption(@Param("polls") Collection<UUID> pollIds);

    @Query("select v.pollId, count(distinct v.userId) from PollVoteJpaEntity v where v.pollId in :polls group by v.pollId")
    List<Object[]> countVoters(@Param("polls") Collection<UUID> pollIds);

    @Query("select v.optionId from PollVoteJpaEntity v where v.pollId in :polls and v.userId = :user")
    List<UUID> myOptions(@Param("polls") Collection<UUID> pollIds, @Param("user") UUID userId);

    @Modifying
    @Query("delete from PollVoteJpaEntity v where v.pollId = :poll and v.userId = :user")
    void deleteMine(@Param("poll") UUID pollId, @Param("user") UUID userId);

    List<PollVoteJpaEntity> findByPollIdOrderByCreatedAtAsc(UUID pollId);
}
