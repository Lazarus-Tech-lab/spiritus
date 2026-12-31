package ru.spiritus.application.port.out;

import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #690: хранилище ботов и их команд (API управления ботами — в #691+). */
public interface BotRepository {
    Bot save(Bot bot);

    Optional<Bot> findByUserId(UUID botUserId);

    BotCommand saveCommand(BotCommand command);

    /** Команды указанных ботов, видимые в чате: scope DEFAULT плюс CHAT именно этого чата. */
    List<BotCommand> findCommands(Collection<UUID> botUserIds, UUID chatId);
}
