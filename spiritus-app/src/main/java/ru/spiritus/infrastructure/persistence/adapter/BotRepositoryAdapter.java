package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.BotRepository;
import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;
import ru.spiritus.infrastructure.persistence.JpaBotCommandRepository;
import ru.spiritus.infrastructure.persistence.JpaBotRepository;
import ru.spiritus.infrastructure.persistence.entity.BotCommandJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.BotJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class BotRepositoryAdapter implements BotRepository {
    private final JpaBotRepository bots;
    private final JpaBotCommandRepository commands;

    public BotRepositoryAdapter(JpaBotRepository bots, JpaBotCommandRepository commands) {
        this.bots = bots;
        this.commands = commands;
    }

    @Override public Bot save(Bot b) {
        return toDomain(bots.save(new BotJpaEntity(b.getUserId(), b.getOwnerId(), b.getTokenHash(), b.getDescription(),
                b.getCreatedAt(), b.getUpdatedAt(), b.isInlineEnabled(), b.getInlinePlaceholder())));
    }

    @Override public Optional<Bot> findByUserId(UUID botUserId) {
        return bots.findById(botUserId).map(BotRepositoryAdapter::toDomain);
    }

    @Override public BotCommand saveCommand(BotCommand c) {
        return toDomain(commands.save(new BotCommandJpaEntity(c.getId(), c.getBotUserId(), c.getScope(), c.getChatId(),
                c.getLanguage(), c.getCommand(), c.getDescription())));
    }

    @Override public List<BotCommand> findCommands(Collection<UUID> botUserIds, UUID chatId) {
        if (botUserIds == null || botUserIds.isEmpty()) return List.of();
        return commands.findVisible(botUserIds, chatId).stream().map(BotRepositoryAdapter::toDomain).toList();
    }

    static Bot toDomain(BotJpaEntity e) {
        return new Bot(e.getUserId(), e.getOwnerId(), e.getTokenHash(), e.getDescription(), e.getCreatedAt(), e.getUpdatedAt(),
                e.isInlineEnabled(), e.getInlinePlaceholder());
    }

    static BotCommand toDomain(BotCommandJpaEntity e) {
        return new BotCommand(e.getId(), e.getBotUserId(), e.getScope(), e.getChatId(), e.getLanguage(),
                e.getCommand(), e.getDescription());
    }
}
