package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ChatBanJpaEntity;

import java.util.UUID;

/** #748: баны участников. */
public interface JpaChatBanRepository extends JpaRepository<ChatBanJpaEntity, ChatBanJpaEntity.Key> {
    @Modifying
    @Query("delete from ChatBanJpaEntity b where b.chatId = :chatId")
    int deleteByChatId(@Param("chatId") UUID chatId);
}
