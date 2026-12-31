package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatTopic;
import ru.spiritus.domain.Message;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Порт: темы форума-группы (#424) и границы прочтения по темам. */
public interface ChatTopicRepository {
    ChatTopic save(ChatTopic topic);
    Optional<ChatTopic> findById(UUID topicId);
    Optional<ChatTopic> findGeneral(UUID chatId);
    /** Темы чата: General первой, затем по давности последнего сообщения (новейшие выше). */
    List<ChatTopic> findByChatId(UUID chatId);
    /** Удалить тему: её сообщения мягко удаляются и отвязываются, закреп из темы снимается, границы прочтения удаляются. */
    void deleteTopic(ChatTopic topic, Instant now);

    Optional<Instant> findReadAt(UUID topicId, UUID userId);
    /** Граница прочтения темы только вперёд (назад не двигается). */
    void saveReadAt(UUID topicId, UUID userId, Instant at);
    Map<UUID, Instant> findReadAts(Collection<UUID> topicIds, UUID userId);

    /** Последнее живое сообщение каждой из переданных тем (ключ — id темы; General — сообщения без темы); запрос на тему. */
    Map<UUID, Message> findLastMessages(UUID chatId, List<ChatTopic> chatTopics);
    /** Точечно сдвинуть last_message_at темы вперёд (без перезаписи остальных полей). */
    void touchLastMessage(UUID topicId, Instant at);
    /** Непрочитанные по темам для userId (ключ — id темы); chatLastReadAt — общая граница чата (null — не читал). */
    Map<UUID, Long> countUnread(UUID chatId, UUID userId, UUID generalTopicId, Instant chatLastReadAt, Instant generalReadAt);
    /** #621: до какого момента тема замьючена у пользователя (темы без mute в карте нет); один запрос на список. */
    Map<UUID, Instant> mutedUntilByTopic(Collection<UUID> topicIds, UUID userId);
    /** #621: поставить mute (mutedUntil != null) или снять (null). */
    void setMute(UUID topicId, UUID userId, Instant mutedUntil);
    /** #629: закрыть уведомления получателя по сообщениям темы (general — сообщения без темы) до upTo. */
    int markNotificationsRead(UUID userId, UUID chatId, UUID topicId, boolean general, Instant upTo);
}
