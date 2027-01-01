package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: тема форума-группы (#424). «General» (general=true) неудаляема и неизменяема по названию; в неё попадают сообщения без темы. */
public class ChatTopic {
    public static final int MAX_TITLE_LENGTH = 128;
    public static final String GENERAL_TITLE = "General";

    private final UUID id;
    private final UUID chatId;
    private String title;
    private Integer iconColor;
    private String iconEmoji;
    private final UUID createdBy;
    private final Instant createdAt;
    private Instant closedAt;
    private final boolean general;
    private Instant lastMessageAt;
    /** #750: номер темы внутри чата (message_thread_id Bot API); General = 1; null — ещё не выдан (выдаёт адаптер при сохранении). */
    private Long threadNum;

    public ChatTopic(UUID id, UUID chatId, String title, Integer iconColor, String iconEmoji, UUID createdBy,
                     Instant createdAt, Instant closedAt, boolean general, Instant lastMessageAt) {
        this(id, chatId, title, iconColor, iconEmoji, createdBy, createdAt, closedAt, general, lastMessageAt, null);
    }

    public ChatTopic(UUID id, UUID chatId, String title, Integer iconColor, String iconEmoji, UUID createdBy,
                     Instant createdAt, Instant closedAt, boolean general, Instant lastMessageAt, Long threadNum) {
        this.id = Objects.requireNonNull(id, "id");
        this.chatId = Objects.requireNonNull(chatId, "chatId");
        this.title = normalizeTitle(title);
        this.iconColor = iconColor;
        this.iconEmoji = normalizeEmoji(iconEmoji);
        this.createdBy = Objects.requireNonNull(createdBy, "createdBy");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.closedAt = closedAt;
        this.general = general;
        this.lastMessageAt = lastMessageAt;
        this.threadNum = threadNum;
    }

    public static ChatTopic create(UUID chatId, String title, Integer iconColor, String iconEmoji, UUID createdBy) {
        return new ChatTopic(UUID.randomUUID(), chatId, title, iconColor, iconEmoji, createdBy, Instant.now(), null, false, null);
    }

    public static ChatTopic createGeneral(UUID chatId, UUID createdBy) {
        return new ChatTopic(UUID.randomUUID(), chatId, GENERAL_TITLE, null, null, createdBy, Instant.now(), null, true, null);
    }

    public void rename(String newTitle) {
        this.title = normalizeTitle(newTitle);
    }

    public void setIcon(Integer iconColor, String iconEmoji) {
        this.iconColor = iconColor;
        this.iconEmoji = normalizeEmoji(iconEmoji);
    }

    public void close(Instant now) {
        if (closedAt == null) this.closedAt = Objects.requireNonNull(now, "now");
    }

    public void reopen() {
        this.closedAt = null;
    }

    public void touchLastMessage(Instant at) {
        if (lastMessageAt == null || at.isAfter(lastMessageAt)) this.lastMessageAt = at;
    }

    public boolean isClosed() { return closedAt != null; }

    static String normalizeTitle(String title) {
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) throw new IllegalArgumentException("title must not be blank");
        if (t.length() > MAX_TITLE_LENGTH) throw new IllegalArgumentException("title must be at most " + MAX_TITLE_LENGTH + " characters");
        return t;
    }

    static String normalizeEmoji(String emoji) {
        if (emoji == null) return null;
        String e = emoji.trim();
        if (e.isEmpty()) return null;
        if (e.length() > 32) throw new IllegalArgumentException("iconEmoji must be at most 32 characters");
        return e;
    }

    public UUID getId() { return id; }
    public UUID getChatId() { return chatId; }
    public String getTitle() { return title; }
    public Integer getIconColor() { return iconColor; }
    public String getIconEmoji() { return iconEmoji; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getClosedAt() { return closedAt; }
    public boolean isGeneral() { return general; }
    public Instant getLastMessageAt() { return lastMessageAt; }
    public Long getThreadNum() { return threadNum; }
    public void assignThreadNum(long num) { if (threadNum == null) this.threadNum = num; }
}
