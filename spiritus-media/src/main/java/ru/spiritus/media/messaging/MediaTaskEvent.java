package ru.spiritus.media.messaging;

import java.util.UUID;

public record MediaTaskEvent(UUID attachmentId, String kind, int attempt) {
    public MediaTaskEvent nextAttempt() {
        return new MediaTaskEvent(attachmentId, kind, attempt + 1);
    }
}
