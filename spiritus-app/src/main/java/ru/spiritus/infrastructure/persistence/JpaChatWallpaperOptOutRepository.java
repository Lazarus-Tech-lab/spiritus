package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatWallpaperOptOutJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** #405 */
public interface JpaChatWallpaperOptOutRepository extends JpaRepository<ChatWallpaperOptOutJpaEntity, ChatWallpaperOptOutJpaEntity.Key> {
    @Query("select o.chatId from ChatWallpaperOptOutJpaEntity o where o.userId = :userId and o.chatId in :chatIds")
    List<UUID> hiddenChatIds(@Param("userId") UUID userId, @Param("chatIds") Collection<UUID> chatIds);
}
