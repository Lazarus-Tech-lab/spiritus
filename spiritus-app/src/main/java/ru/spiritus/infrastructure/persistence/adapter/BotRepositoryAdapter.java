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

    /** #695: id всех ботов в памяти; null — нужно перечитать (после save/delete). */
    private volatile java.util.Set<UUID> botIds;
    /** Поколение кеша: перечитанный список кладём, только если за время чтения не было сброса. */
    private final java.util.concurrent.atomic.AtomicLong botIdsGen = new java.util.concurrent.atomic.AtomicLong();

    @Override public boolean isBot(UUID userId) {
        java.util.Set<UUID> ids = botIds;
        if (ids == null) {
            long gen = botIdsGen.get();
            ids = java.util.Set.copyOf(bots.findAllUserIds());
            synchronized (botIdsGen) {
                if (botIdsGen.get() == gen) botIds = ids;
            }
        }
        return userId != null && ids.contains(userId);
    }

    /** Сброс кеша сейчас и после коммита TX (иначе параллельное чтение закешировало бы состояние до коммита). */
    private void invalidateBotIds() {
        resetBotIds();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { resetBotIds(); }
                    });
        }
    }

    private void resetBotIds() {
        synchronized (botIdsGen) {
            botIdsGen.incrementAndGet();
            botIds = null;
        }
    }

    @Override public Bot save(Bot b) {
        invalidateBotIds();
        return toDomain(bots.save(new BotJpaEntity(b.getUserId(), b.getOwnerId(), b.getTokenHash(), b.getDescription(),
                b.getCreatedAt(), b.getUpdatedAt(), b.isInlineEnabled(), b.getInlinePlaceholder())
                .withBotFatherFields(b.getTokenPrefix(), b.getAbout(), b.isPrivacyMode(), b.isCanJoinGroups(), b.getRevokedAt())));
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

    @Override public List<Bot> findByOwner(UUID ownerId) {
        return bots.findByOwnerIdOrderByCreatedAtAsc(ownerId).stream().map(BotRepositoryAdapter::toDomain).toList();
    }

    @Override public long countByOwner(UUID ownerId) { return bots.countByOwnerId(ownerId); }

    @Override public Optional<Bot> findByTokenHash(String tokenHash) {
        return tokenHash == null ? Optional.empty() : bots.findByTokenHash(tokenHash).map(BotRepositoryAdapter::toDomain);
    }

    @Override public void delete(Bot bot) {
        invalidateBotIds();
        commands.deleteByBot(bot.getUserId());
        bots.deleteById(bot.getUserId());
    }

    @Override public void replaceCommands(UUID botUserId, List<BotCommand> list) {
        commands.deleteByBot(botUserId);
        for (BotCommand c : list) saveCommand(c);
    }

    private List<BotCommandJpaEntity> inArea(UUID botUserId, BotCommand.Scope scope, UUID chatId, String language) {
        BotCommand.Scope sc = scope == null ? BotCommand.Scope.DEFAULT : scope;
        String lang = language == null || language.isBlank() ? null : language.trim().toLowerCase(java.util.Locale.ROOT);
        return commands.findByBotUserId(botUserId).stream()
                .filter(e -> e.getScope() == sc)
                .filter(e -> sc == BotCommand.Scope.DEFAULT || java.util.Objects.equals(e.getChatId(), chatId))
                .filter(e -> java.util.Objects.equals(e.getLanguage(), lang))
                .toList();
    }

    @Override @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<BotCommand> findCommands(UUID botUserId, BotCommand.Scope scope, UUID chatId, String language) {
        return inArea(botUserId, scope, chatId, language).stream().map(BotRepositoryAdapter::toDomain).toList();
    }

    @Override @org.springframework.transaction.annotation.Transactional
    public void replaceCommands(UUID botUserId, BotCommand.Scope scope, UUID chatId, String language, List<BotCommand> list) {
        commands.deleteAll(inArea(botUserId, scope, chatId, language));
        commands.flush();
        for (BotCommand c : list) saveCommand(c);
    }

    @Override public List<Bot> findAll(int page, int size) {
        return bots.findByOwnerIdIsNotNull(org.springframework.data.domain.PageRequest.of(page, size,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt")))
                .stream().map(BotRepositoryAdapter::toDomain).toList();
    }

    @Override public long countAll() { return bots.findByOwnerIdIsNotNull(org.springframework.data.domain.PageRequest.of(0, 1)).getTotalElements(); }

    @Override public java.util.Map<UUID, String> findDescriptions(Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) return java.util.Map.of();
        java.util.Map<UUID, String> result = new java.util.HashMap<>();
        for (Object[] row : bots.findDescriptions(ids)) {
            String d = (String) row[1];
            if (d != null && !d.isBlank()) result.put((UUID) row[0], d);
        }
        return result;
    }

    static Bot toDomain(BotJpaEntity e) {
        return new Bot(e.getUserId(), e.getOwnerId(), e.getTokenHash(), e.getDescription(), e.getCreatedAt(), e.getUpdatedAt(),
                e.isInlineEnabled(), e.getInlinePlaceholder())
                .withBotFatherFields(e.getTokenPrefix(), e.getAbout(), e.isPrivacyMode(), e.isCanJoinGroups(), e.getRevokedAt());
    }

    static BotCommand toDomain(BotCommandJpaEntity e) {
        return new BotCommand(e.getId(), e.getBotUserId(), e.getScope(), e.getChatId(), e.getLanguage(),
                e.getCommand(), e.getDescription());
    }
}
