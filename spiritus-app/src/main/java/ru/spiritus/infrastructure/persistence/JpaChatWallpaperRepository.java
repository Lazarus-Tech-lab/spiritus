package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatWallpaperJpaEntity;

import java.util.UUID;

/** #405 */
public interface JpaChatWallpaperRepository extends JpaRepository<ChatWallpaperJpaEntity, UUID> {
    @Query("select count(w) > 0 from ChatWallpaperJpaEntity w, ChatParticipantJpaEntity p "
            + "where w.attachmentId = :attachmentId and p.chatId = w.chatId and p.userId = :userId")
    boolean isWallpaperOfChatWith(@Param("attachmentId") UUID attachmentId, @Param("userId") UUID userId);
}
