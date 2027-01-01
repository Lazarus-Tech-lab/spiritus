package ru.spiritus.application.port.out;

import ru.spiritus.domain.Bot;
import ru.spiritus.domain.BotCommand;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #690: хранилище ботов и их команд; #694: выборки для @botfather и админки. */
public interface BotRepository {
    Bot save(Bot bot);

    Optional<Bot> findByUserId(UUID botUserId);

    BotCommand saveCommand(BotCommand command);

    /** Команды указанных ботов, видимые в чате: scope DEFAULT плюс CHAT именно этого чата. */
    List<BotCommand> findCommands(Collection<UUID> botUserIds, UUID chatId);

    List<Bot> findByOwner(UUID ownerId);

    long countByOwner(UUID ownerId);

    Optional<Bot> findByTokenHash(String tokenHash);

    void delete(Bot bot);

    /** Заменяет все команды бота (пустой список — удаляет). */
    void replaceCommands(UUID botUserId, List<BotCommand> commands);

    /** #696: команды бота одной области (scope DEFAULT — chatId игнорируется) и языка (null — без языка). */
    List<BotCommand> findCommands(UUID botUserId, BotCommand.Scope scope, UUID chatId, String language);

    /** #696: заменяет команды бота только в указанной области и языке; остальные не трогает. */
    void replaceCommands(UUID botUserId, BotCommand.Scope scope, UUID chatId, String language, List<BotCommand> commands);

    /** Боты с владельцем, новые первыми. */
    List<Bot> findAll(int page, int size);

    long countAll();

    /** #710: описания ботов одним запросом (userId -> description); пустые и отсутствующие не включаются. */
    java.util.Map<UUID, String> findDescriptions(Collection<UUID> botUserIds);

    /** #695: пользователь — бот? Ответ из кеша id ботов в памяти (без запроса в БД; сбрасывается в save/delete). */
    boolean isBot(UUID userId);
}
