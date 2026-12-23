package ru.spiritus.notification.persistence;

import org.springframework.stereotype.Repository;
import ru.spiritus.notification.port.out.MentionReader;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Адаптер чтения упоминаний для SSE (#25). */
@Repository
public class MentionReaderAdapter implements MentionReader {
    private final JpaMessageMentionRepository jpa;

    public MentionReaderAdapter(JpaMessageMentionRepository jpa) {
        this.jpa = jpa;
    }

    @Override public java.util.Set<UUID> mentionedUserIds(UUID messageId) {
        if (messageId == null) return java.util.Set.of();
        return jpa.findByMessageIdIn(java.util.List.of(messageId)).stream().map(e -> e.getUserId()).collect(java.util.stream.Collectors.toSet());
    }

    @Override public boolean isMentioned(UUID messageId, UUID userId) {
        return messageId != null && userId != null && jpa.existsByMessageIdAndUserId(messageId, userId);
    }

    @Override public Set<UUID> mentionedMessageIds(UUID userId, Collection<UUID> messageIds) {
        if (userId == null || messageIds == null || messageIds.isEmpty()) {
            return Collections.emptySet();
        }
        return jpa.findByMessageIdIn(messageIds).stream()
                .filter(m -> userId.equals(m.getUserId()))
                .map(m -> m.getMessageId())
                .collect(Collectors.toSet());
    }
}
