package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.BotCommandJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #690: команды ботов. */
public interface JpaBotCommandRepository extends JpaRepository<BotCommandJpaEntity, UUID> {

    @org.springframework.data.jpa.repository.Modifying
    @Query("delete from BotCommandJpaEntity c where c.botUserId = :botId")
    void deleteByBot(@Param("botId") UUID botId);

    List<BotCommandJpaEntity> findByBotUserId(UUID botUserId);

    @Query("""
            select c from BotCommandJpaEntity c
            where c.botUserId in :botIds
              and (c.scope = ru.spiritus.domain.BotCommand.Scope.DEFAULT
                   or (c.scope = ru.spiritus.domain.BotCommand.Scope.CHAT and c.chatId = :chatId))
            """)
    List<BotCommandJpaEntity> findVisible(@Param("botIds") Collection<UUID> botIds, @Param("chatId") UUID chatId);
}
