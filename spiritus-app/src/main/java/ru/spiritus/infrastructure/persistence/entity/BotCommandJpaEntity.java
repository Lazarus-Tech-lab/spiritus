package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.BotCommand;

import java.util.UUID;

/** #690: команда бота (подсказки «/»). */
@Entity
@Table(name = "bot_commands")
public class BotCommandJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(name = "bot_user_id", nullable = false)
    private UUID botUserId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private BotCommand.Scope scope;

    @Column(name = "chat_id")
    private UUID chatId;

    @Column(length = 8)
    private String language;

    @Column(nullable = false, length = 32)
    private String command;

    @Column(nullable = false, length = 256)
    private String description;

    protected BotCommandJpaEntity() {}

    public BotCommandJpaEntity(UUID id, UUID botUserId, BotCommand.Scope scope, UUID chatId, String language,
                               String command, String description) {
        this.id = id; this.botUserId = botUserId; this.scope = scope; this.chatId = chatId;
        this.language = language; this.command = command; this.description = description;
    }
    public UUID getId() { return id; }
    public UUID getBotUserId() { return botUserId; }
    public BotCommand.Scope getScope() { return scope; }
    public UUID getChatId() { return chatId; }
    public String getLanguage() { return language; }
    public String getCommand() { return command; }
    public String getDescription() { return description; }
}
