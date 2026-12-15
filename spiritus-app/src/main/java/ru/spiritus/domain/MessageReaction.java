package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Реакция пользователя на сообщение (#9). Одна на пользователя: новая заменяет прежнюю.
 * emoji — один эмодзи (до 16 UTF-16 символов: флаги, семьи и модификаторы кожи длиннее одного символа).
 */
public class MessageReaction {
    public static final int MAX_EMOJI_LENGTH = 16;

    private final UUID id;
    private final UUID messageId;
    private final UUID userId;
    private final String emoji;
    private final Instant createdAt;

    public MessageReaction(UUID id, UUID messageId, UUID userId, String emoji, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.messageId = Objects.requireNonNull(messageId, "messageId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.emoji = normalizeEmoji(emoji);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public static MessageReaction create(UUID messageId, UUID userId, String emoji) {
        return new MessageReaction(UUID.randomUUID(), messageId, userId, emoji, Instant.now());
    }

    /** Эмодзи без пробелов, букв и цифр ASCII; иначе IllegalArgumentException. */
    public static String normalizeEmoji(String emoji) {
        if (emoji == null) throw new IllegalArgumentException("emoji is required");
        String e = emoji.strip();
        if (e.isEmpty() || e.length() > MAX_EMOJI_LENGTH) {
            throw new IllegalArgumentException("emoji must be 1.." + MAX_EMOJI_LENGTH + " chars");
        }
        for (int i = 0; i < e.length(); i++) {
            char c = e.charAt(i);
            if (c < 0x80) {
                // ASCII допустим только в keycap-эмодзи (1️⃣, #️⃣, *️⃣): за символом идёт U+FE0F или U+20E3.
                boolean keycap = (Character.isDigit(c) || c == '#' || c == '*') && i + 1 < e.length()
                        && (e.charAt(i + 1) == '\uFE0F' || e.charAt(i + 1) == '\u20E3');
                if (!keycap) throw new IllegalArgumentException("emoji must not contain plain text");
            }
        }
        return e;
    }

    public UUID getId() { return id; }
    public UUID getMessageId() { return messageId; }
    public UUID getUserId() { return userId; }
    public String getEmoji() { return emoji; }
    public Instant getCreatedAt() { return createdAt; }
}
