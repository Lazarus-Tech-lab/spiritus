package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.ScheduledMessageRepository;
import ru.spiritus.domain.ScheduledMessage;
import ru.spiritus.infrastructure.persistence.JpaScheduledMessageRepository;
import ru.spiritus.infrastructure.persistence.entity.ScheduledMessageJpaEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #26 (B13): адаптер отложенных сообщений. */
@Component
public class ScheduledMessageRepositoryAdapter implements ScheduledMessageRepository {
    private final JpaScheduledMessageRepository jpa;

    public ScheduledMessageRepositoryAdapter(JpaScheduledMessageRepository jpa) { this.jpa = jpa; }

    @Override public ScheduledMessage save(ScheduledMessage m) {
        return toDomain(jpa.save(new ScheduledMessageJpaEntity(m.getId(), m.getChatId(), m.getAuthorId(), m.getBody(),
                m.getReplyToMessageId(), m.getTopicId(), m.getSendAt(), m.getStatus().name(), m.getMessageId(), m.getError(),
                m.getCreatedAt(), m.getUpdatedAt())));
    }

    @Override public Optional<ScheduledMessage> findById(UUID id) { return jpa.findById(id).map(this::toDomain); }

    @Override public List<ScheduledMessage> findPending(UUID authorId, UUID chatId) {
        return jpa.findByAuthorIdAndChatIdAndStatusOrderBySendAtAsc(authorId, chatId, ScheduledMessage.Status.PENDING.name())
                .stream().map(this::toDomain).toList();
    }

    @Override public List<UUID> findDueIds(Instant now, Instant staleBefore, int limit) {
        return jpa.findDueIds(now, staleBefore, PageRequest.of(0, limit));
    }

    @Override public boolean claim(UUID id, Instant now, Instant staleBefore) { return jpa.claim(id, now, staleBefore) == 1; }

    @Override public boolean editIfPending(UUID id, String body, Instant sendAt, Instant now) {
        return jpa.editIfPending(id, body, sendAt, now) == 1;
    }

    @Override public boolean cancelIfPending(UUID id, Instant now) { return jpa.cancelIfPending(id, now) == 1; }

    @Override public void markSent(UUID id, UUID messageId, Instant now) { jpa.markSent(id, messageId, now); }

    @Override public void markFailed(UUID id, String error, Instant now) { jpa.markFailed(id, error, now); }

    private ScheduledMessage toDomain(ScheduledMessageJpaEntity e) {
        return new ScheduledMessage(e.getId(), e.getChatId(), e.getAuthorId(), e.getBody(), e.getReplyToMessageId(), e.getTopicId(),
                e.getSendAt(), ScheduledMessage.Status.valueOf(e.getStatus()), e.getMessageId(), e.getError(),
                e.getCreatedAt(), e.getUpdatedAt());
    }
}
