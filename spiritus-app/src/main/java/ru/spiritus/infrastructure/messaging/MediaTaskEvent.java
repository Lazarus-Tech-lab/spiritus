package ru.spiritus.infrastructure.messaging;

import ru.spiritus.domain.Attachment;

import java.util.UUID;

/** Задача медиа-обработки (очередь media-processing). */
public record MediaTaskEvent(UUID attachmentId, String kind, int attempt) {
    public static MediaTaskEvent of(Attachment attachment) {
        return new MediaTaskEvent(attachment.getId(), attachment.getKind().name(), 0);
    }
    public MediaTaskEvent nextAttempt() {
        return new MediaTaskEvent(attachmentId, kind, attempt + 1);
    }
}
