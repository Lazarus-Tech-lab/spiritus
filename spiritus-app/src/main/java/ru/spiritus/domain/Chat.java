package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: Chat. title для GROUP/CHANNEL, allowComments только для CHANNEL. Без Spring/JPA. */
public class Chat {
    private UUID id;
    private ChatType type;
    private String title;
    private boolean allowComments;
    private UUID createdBy;
    private Instant createdAt;
    private Instant updatedAt;

    public Chat(UUID id, ChatType type, String title, boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        if (type == ChatType.GROUP || type == ChatType.CHANNEL) {
            this.title = User.requireNonBlank(title, "title");
        } else {
            this.title = null;
        }
        this.allowComments = type == ChatType.CHANNEL && allowComments;
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static Chat createDirect(UUID createdBy) {
        Instant now = Instant.now();
        return new Chat(UUID.randomUUID(), ChatType.DIRECT, null, false, createdBy, now, now);
    }

    public static Chat createGroup(String title, UUID createdBy) {
        Instant now = Instant.now();
        return new Chat(UUID.randomUUID(), ChatType.GROUP, title, false, createdBy, now, now);
    }

    public static Chat createChannel(String title, UUID createdBy, boolean allowComments) {
        Instant now = Instant.now();
        return new Chat(UUID.randomUUID(), ChatType.CHANNEL, title, allowComments, createdBy, now, now);
    }

    public static Chat createSecret(UUID createdBy) {
        Instant now = Instant.now();
        return new Chat(UUID.randomUUID(), ChatType.SECRET, null, false, createdBy, now, now);
    }

    public static Chat createSelf(UUID userId) {
        Instant now = Instant.now();
        return new Chat(UUID.randomUUID(), ChatType.SELF, null, false, userId, now, now);
    }

    public void setAllowComments(boolean allowComments) {
        if (type != ChatType.CHANNEL) {
            throw new IllegalArgumentException("allowComments is only for CHANNEL chats");
        }
        this.allowComments = allowComments;
        this.updatedAt = Instant.now();
    }

    public void touch(Instant now) {
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public boolean isDirect() { return type == ChatType.DIRECT; }
    public boolean isGroup() { return type == ChatType.GROUP; }
    public boolean isSelf() { return type == ChatType.SELF; }
    public boolean isChannel() { return type == ChatType.CHANNEL; }
    public boolean isSecret() { return type == ChatType.SECRET; }

    public UUID getId() { return id; }
    public ChatType getType() { return type; }
    public String getTitle() { return title; }
    public boolean isAllowComments() { return allowComments; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
