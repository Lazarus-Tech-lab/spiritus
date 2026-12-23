package ru.spiritus.domain;

import java.time.Instant;
import java.util.UUID;

/** #327: опрос (POLL) или список задач (CHECKLIST), привязанный к сообщению. */
public record Poll(UUID id, UUID messageId, String kind, String question, boolean multiple, boolean anonymous,
                   boolean closed, Instant createdAt) {
    public static final String POLL = "POLL";
    public static final String CHECKLIST = "CHECKLIST";
    public static final int MAX_QUESTION = 300;
    public static final int MAX_OPTION = 100;
    public static final int MAX_OPTIONS = 12;

    public Poll close() { return new Poll(id, messageId, kind, question, multiple, anonymous, true, createdAt); }
    public boolean isChecklist() { return CHECKLIST.equals(kind); }
}
