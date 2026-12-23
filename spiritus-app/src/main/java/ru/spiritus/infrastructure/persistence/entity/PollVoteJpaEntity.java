package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #327: poll_votes. */
@Entity
@Table(name = "poll_votes")
public class PollVoteJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "poll_id", nullable = false) private UUID pollId;
    @Column(name = "option_id", nullable = false) private UUID optionId;
    @Column(name = "user_id", nullable = false) private UUID userId;
    @Column(name = "created_at", nullable = false) private Instant createdAt;

    protected PollVoteJpaEntity() {}

    public PollVoteJpaEntity(UUID id, UUID pollId, UUID optionId, UUID userId, Instant createdAt) {
        this.id = id; this.pollId = pollId; this.optionId = optionId; this.userId = userId; this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getPollId() { return pollId; }
    public UUID getOptionId() { return optionId; }
    public UUID getUserId() { return userId; }
}
