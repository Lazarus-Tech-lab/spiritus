package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: Chat. title для GROUP/CHANNEL, allowComments только для CHANNEL. Без Spring/JPA. */
public class Chat {
    private UUID id;
    private ChatType type;
    private String title;
    /** #82: описание и аватарка — только GROUP/CHANNEL; в остальных типах всегда null. */
    private String description;
    private String avatarStorageKey;
    private boolean allowComments;
    /** #424: группа в режиме тем (форум). Только GROUP. */
    private boolean forum;
    private UUID createdBy;
    private Instant createdAt;
    private Instant updatedAt;
    /** #690: числовой id (выдаёт хранилище при первом insert; null у ещё не сохранённого). */
    private Long tgNum;

    public Long getTgNum() { return tgNum; }
    public Chat withTgNum(Long tgNum) { this.tgNum = tgNum; return this; }

    public Chat(UUID id, ChatType type, String title, boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this(id, type, title, null, null, allowComments, createdBy, createdAt, updatedAt);
    }

    public Chat(UUID id, ChatType type, String title, String description, String avatarStorageKey,
                boolean allowComments, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this(id, type, title, description, avatarStorageKey, allowComments, false, createdBy, createdAt, updatedAt);
    }

    public Chat(UUID id, ChatType type, String title, String description, String avatarStorageKey,
                boolean allowComments, boolean forum, UUID createdBy, Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.type = Objects.requireNonNull(type, "type");
        if (type == ChatType.GROUP || type == ChatType.CHANNEL) {
            this.title = User.requireNonBlank(title, "title");
            this.description = description;
            this.avatarStorageKey = avatarStorageKey;
        } else {
            this.title = null;
            this.description = null;
            this.avatarStorageKey = null;
        }
        this.allowComments = type == ChatType.CHANNEL && allowComments;
        this.forum = type == ChatType.GROUP && forum;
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

    /** #82: описание до 255 символов; пустая строка очищает. Только GROUP/CHANNEL. */
    public void setDescription(String description) {
        if (type != ChatType.GROUP && type != ChatType.CHANNEL) {
            throw new IllegalArgumentException("description is only for GROUP and CHANNEL chats");
        }
        String trimmed = description == null ? null : description.trim();
        if (trimmed != null && trimmed.isEmpty()) trimmed = null;
        if (trimmed != null && trimmed.length() > 255) {
            throw new IllegalArgumentException("description must be at most 255 characters");
        }
        this.description = trimmed;
        this.updatedAt = Instant.now();
    }

    /** #82: аватарка чата; null снимает. Только GROUP/CHANNEL. */
    public void setAvatarStorageKey(String avatarStorageKey) {
        if (type != ChatType.GROUP && type != ChatType.CHANNEL) {
            throw new IllegalArgumentException("avatar is only for GROUP and CHANNEL chats");
        }
        this.avatarStorageKey = avatarStorageKey == null || avatarStorageKey.isBlank() ? null : avatarStorageKey;
        this.updatedAt = Instant.now();
    }

    public void setAllowComments(boolean allowComments) {
        if (type != ChatType.CHANNEL) {
            throw new IllegalArgumentException("allowComments is only for CHANNEL chats");
        }
        this.allowComments = allowComments;
        this.updatedAt = Instant.now();
    }

    /** #424: включить/выключить режим тем; только GROUP. */
    public void setForum(boolean forum) {
        if (type != ChatType.GROUP) {
            throw new IllegalArgumentException("forum is only for GROUP chats");
        }
        this.forum = forum;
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
    public String getDescription() { return description; }
    public String getAvatarStorageKey() { return avatarStorageKey; }
    public boolean isAllowComments() { return allowComments; }
    public boolean isForum() { return forum; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
