package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.CallRepository;
import ru.spiritus.domain.Call;
import ru.spiritus.domain.CallEndReason;
import ru.spiritus.domain.CallState;
import ru.spiritus.infrastructure.persistence.JpaCallRepository;
import ru.spiritus.infrastructure.persistence.entity.CallJpaEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** #465: адаптер звонков. */
@Component
public class CallRepositoryAdapter implements CallRepository {
    private final JpaCallRepository jpa;

    public CallRepositoryAdapter(JpaCallRepository jpa) { this.jpa = jpa; }

    @Override public Call save(Call c) { return toDomain(jpa.saveAndFlush(toEntity(c))); }
    @Override public Optional<Call> findById(UUID id) { return jpa.findById(id).map(CallRepositoryAdapter::toDomain); }

    @Override public boolean accept(UUID id, UUID calleeSessionId, Instant now) { return jpa.accept(id, calleeSessionId, now) == 1; }
    @Override public boolean end(UUID id, CallState from, CallEndReason reason, Instant now) {
        return jpa.end(id, from.name(), reason.name(), now) == 1;
    }
    @Override public void markVideoUsed(UUID id) { jpa.markVideoUsed(id); }
    @Override public void attachMessage(UUID id, UUID messageId) { jpa.attachMessage(id, messageId); }

    @Override public Optional<Call> findActiveFor(UUID userId) {
        return jpa.findActiveFor(userId, PageRequest.of(0, 1)).stream().findFirst().map(CallRepositoryAdapter::toDomain);
    }
    @Override public List<Call> findHistory(UUID userId, Instant cursorCreatedAt, UUID cursorId, int limit) {
        PageRequest page = PageRequest.of(0, limit);
        List<CallJpaEntity> rows = cursorCreatedAt == null || cursorId == null
                ? jpa.history(userId, page) : jpa.historyAfter(userId, cursorCreatedAt, cursorId, page);
        return rows.stream().map(CallRepositoryAdapter::toDomain).toList();
    }
    @Override public List<Call> findRingingCreatedBefore(Instant threshold) {
        return jpa.ringingBefore(threshold).stream().map(CallRepositoryAdapter::toDomain).toList();
    }
    @Override public List<Call> findActiveAnsweredBefore(Instant threshold) {
        return jpa.activeAnsweredBefore(threshold).stream().map(CallRepositoryAdapter::toDomain).toList();
    }
    @Override public Map<UUID, Call> findByMessageIds(Collection<UUID> messageIds) {
        Map<UUID, Call> out = new HashMap<>();
        if (messageIds == null || messageIds.isEmpty()) return out;
        for (CallJpaEntity e : jpa.findByMessageIds(messageIds)) out.put(e.getMessageId(), toDomain(e));
        return out;
    }
    @Override public boolean existsByMessageId(UUID messageId) { return jpa.existsByMessageId(messageId); }

    static CallJpaEntity toEntity(Call c) {
        return new CallJpaEntity(c.getId(), c.getChatId(), c.getCallerId(), c.getCalleeId(), c.getCallerSessionId(),
                c.getCalleeSessionId(), c.getState().name(), c.getReason() == null ? null : c.getReason().name(),
                c.isVideo(), c.isVideoUsed(), c.getCreatedAt(), c.getAnsweredAt(), c.getEndedAt(), c.getMessageId());
    }

    static Call toDomain(CallJpaEntity e) {
        return new Call(e.getId(), e.getChatId(), e.getCallerId(), e.getCalleeId(), e.getCallerSessionId(),
                e.getCalleeSessionId(), CallState.valueOf(e.getStatus()),
                e.getEndReason() == null ? null : CallEndReason.valueOf(e.getEndReason()),
                e.isVideo(), e.isVideoUsed(), e.getCreatedAt(), e.getAnsweredAt(), e.getEndedAt(), e.getMessageId());
    }
}
