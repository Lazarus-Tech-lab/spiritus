package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/** #327: poll_options. */
@Entity
@Table(name = "poll_options")
public class PollOptionJpaEntity {
    @Id @Column(nullable = false) private UUID id;
    @Column(name = "poll_id", nullable = false) private UUID pollId;
    @Column(nullable = false) private int position;
    @Column(nullable = false, length = 100) private String text;
    @Column(name = "done_by") private UUID doneBy;
    @Column(name = "done_at") private Instant doneAt;

    protected PollOptionJpaEntity() {}

    public PollOptionJpaEntity(UUID id, UUID pollId, int position, String text, UUID doneBy, Instant doneAt) {
        this.id = id; this.pollId = pollId; this.position = position; this.text = text; this.doneBy = doneBy; this.doneAt = doneAt;
    }

    public UUID getId() { return id; }
    public UUID getPollId() { return pollId; }
    public int getPosition() { return position; }
    public String getText() { return text; }
    public UUID getDoneBy() { return doneBy; }
    public Instant getDoneAt() { return doneAt; }
}
