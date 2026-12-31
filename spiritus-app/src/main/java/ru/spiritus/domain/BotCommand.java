package ru.spiritus.domain;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * #690: команда бота для подсказок «/». scope DEFAULT — везде, где бот есть; CHAT — только в чате chatId.
 * language null — команда для любого языка (запасной вариант).
 */
public class BotCommand {
    public enum Scope { DEFAULT, CHAT }

    private static final Pattern COMMAND = Pattern.compile("[a-z0-9_]{1,32}");

    private final UUID id;
    private final UUID botUserId;
    private final Scope scope;
    private final UUID chatId;
    private final String language;
    private final String command;
    private final String description;

    public BotCommand(UUID id, UUID botUserId, Scope scope, UUID chatId, String language, String command, String description) {
        this.id = Objects.requireNonNull(id, "id");
        this.botUserId = Objects.requireNonNull(botUserId, "botUserId");
        this.scope = scope == null ? Scope.DEFAULT : scope;
        if (this.scope == Scope.CHAT && chatId == null) throw new IllegalArgumentException("chatId required for CHAT scope");
        this.chatId = this.scope == Scope.CHAT ? chatId : null;
        this.language = language == null || language.isBlank() ? null : language.trim().toLowerCase(java.util.Locale.ROOT);
        if (command == null || !COMMAND.matcher(command).matches()) {
            throw new IllegalArgumentException("command must match [a-z0-9_]{1,32}");
        }
        this.command = command;
        if (description == null || description.isBlank() || description.length() > 256) {
            throw new IllegalArgumentException("description must be 1..256 characters");
        }
        this.description = description;
    }

    public UUID getId() { return id; }
    public UUID getBotUserId() { return botUserId; }
    public Scope getScope() { return scope; }
    public UUID getChatId() { return chatId; }
    public String getLanguage() { return language; }
    public String getCommand() { return command; }
    public String getDescription() { return description; }
}
