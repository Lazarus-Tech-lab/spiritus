package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.PollRepository;
import ru.spiritus.domain.Poll;
import ru.spiritus.domain.PollOption;
import ru.spiritus.infrastructure.persistence.JpaPollRepository;
import ru.spiritus.infrastructure.persistence.entity.PollJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.PollOptionJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.PollVoteJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** #327: адаптер опросов. */
@Component
public class PollRepositoryAdapter implements PollRepository {
    private final JpaPollRepository polls;
    private final ru.spiritus.infrastructure.persistence.JpaPollOptionRepository options;
    private final ru.spiritus.infrastructure.persistence.JpaPollVoteRepository votes;

    public PollRepositoryAdapter(JpaPollRepository polls, ru.spiritus.infrastructure.persistence.JpaPollOptionRepository options, ru.spiritus.infrastructure.persistence.JpaPollVoteRepository votes) {
        this.polls = polls; this.options = options; this.votes = votes;
    }

    @Override public Poll save(Poll p) {
        return toDomain(polls.save(new PollJpaEntity(p.id(), p.messageId(), p.kind(), p.question(), p.multiple(), p.anonymous(), p.closed(), p.createdAt())));
    }

    @Override public void saveOptions(List<PollOption> list) { options.saveAll(list.stream().map(PollRepositoryAdapter::toEntity).toList()); }

    @Override public PollOption saveOption(PollOption o) { return toDomain(options.save(toEntity(o))); }

    @Override public Optional<Poll> findByMessageId(UUID messageId) { return polls.findByMessageId(messageId).map(PollRepositoryAdapter::toDomain); }

    @Override public List<Poll> findByMessageIds(Collection<UUID> ids) {
        return ids.isEmpty() ? List.of() : polls.findByMessageIdIn(ids).stream().map(PollRepositoryAdapter::toDomain).toList();
    }

    @Override public List<PollOption> options(Collection<UUID> pollIds) {
        return pollIds.isEmpty() ? List.of() : options.findByPollIdInOrderByPositionAsc(pollIds).stream().map(PollRepositoryAdapter::toDomain).toList();
    }

    @Override public Map<UUID, Long> voteCounts(Collection<UUID> pollIds) { return pairs(pollIds.isEmpty() ? List.of() : votes.countByOption(pollIds)); }

    @Override public Map<UUID, Long> voterCounts(Collection<UUID> pollIds) { return pairs(pollIds.isEmpty() ? List.of() : votes.countVoters(pollIds)); }

    @Override public Set<UUID> myVotes(Collection<UUID> pollIds, UUID userId) {
        return userId == null || pollIds.isEmpty() ? Set.of() : new HashSet<>(votes.myOptions(pollIds, userId));
    }

    @Override @Transactional
    public void replaceVotes(UUID pollId, UUID userId, Collection<UUID> optionIds) {
        votes.deleteMine(pollId, userId);
        votes.flush();
        Instant now = Instant.now();
        votes.saveAll(optionIds.stream().map(o -> new PollVoteJpaEntity(UUID.randomUUID(), pollId, o, userId, now)).toList());
    }

    @Override public List<UUID[]> votes(UUID pollId) {
        return votes.findByPollIdOrderByCreatedAtAsc(pollId).stream().map(v -> new UUID[]{v.getOptionId(), v.getUserId()}).toList();
    }

    private static Map<UUID, Long> pairs(List<Object[]> rows) {
        Map<UUID, Long> m = new HashMap<>();
        for (Object[] r : rows) m.put((UUID) r[0], ((Number) r[1]).longValue());
        return m;
    }

    private static Poll toDomain(PollJpaEntity e) {
        return new Poll(e.getId(), e.getMessageId(), e.getKind(), e.getQuestion(), e.isMultiple(), e.isAnonymous(), e.isClosed(), e.getCreatedAt());
    }
    private static PollOption toDomain(PollOptionJpaEntity e) {
        return new PollOption(e.getId(), e.getPollId(), e.getPosition(), e.getText(), e.getDoneBy(), e.getDoneAt());
    }
    private static PollOptionJpaEntity toEntity(PollOption o) {
        return new PollOptionJpaEntity(o.id(), o.pollId(), o.position(), o.text(), o.doneBy(), o.doneAt());
    }
}
