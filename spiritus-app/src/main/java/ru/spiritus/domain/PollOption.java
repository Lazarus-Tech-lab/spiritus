package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #327: вариант ответа опроса / пункт списка (doneBy/doneAt — кто и когда отметил пункт списка). */
public record PollOption(UUID id, UUID pollId, int position, String text, UUID doneBy, Instant doneAt) {
    public PollOption toggled(UUID userId, Instant now) {
        return doneBy == null ? new PollOption(id, pollId, position, text, userId, now) : new PollOption(id, pollId, position, text, null, null);
    }
}
