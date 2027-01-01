package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ChatTopicRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatTopic;
import ru.spiritus.domain.Message;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * #424: темы (форум) в группах. Форум включают/выключают OWNER/ADMIN; темы создают все участники;
 * переименовывают/закрывают/удаляют автор темы и OWNER/ADMIN; «General» неудаляема и неизменяема
 * (в неё попадают сообщения без темы и все старые сообщения группы).
 * Всё аддитивно: без {@code topicId} клиент видит форум как обычную группу.
 * Изменения тем — событие {@code chat.topics} (клиент перечитывает список тем).
 */
@Service
public class ChatTopicService {
    public record TopicView(ChatTopic topic, Message lastMessage, long unreadCount, Instant mutedUntil) {}
    /** Область ленты: ALL — вся группа (совместимость), GENERAL — сообщения без темы, TOPIC — тема topicId. */
    public record FeedScope(MessageRepository.TopicScope scope, UUID topicId) {
        public static final FeedScope ALL = new FeedScope(MessageRepository.TopicScope.ALL, null);
    }

    private final ChatTopicRepository topics;
    private final ChatRepository chatRepository;
    private final MessageEventPublisher eventPublisher;

    public ChatTopicService(ChatTopicRepository topics, ChatRepository chatRepository, MessageEventPublisher eventPublisher) {
        this.topics = topics;
        this.chatRepository = chatRepository;
        this.eventPublisher = eventPublisher;
    }

    /** Включить/выключить форум. Выключение сохраняет темы и topic_id сообщений, лента снова общая. */
    @Transactional
    public void setForum(UUID actorId, UUID chatId, boolean enabled) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, actorId);
        if (!chat.isGroup()) throw ApiException.validation("forum mode is supported only for groups");
        if (!isModerator(me)) throw ApiException.forbidden("only the owner or an admin can switch forum mode");
        if (enabled && topics.findGeneral(chatId).isEmpty()) {
            topics.save(ChatTopic.createGeneral(chatId, chat.getCreatedBy()));
        }
        if (chat.isForum() != enabled) {
            chat.setForum(enabled);
            chatRepository.saveChat(chat);
        }
        publish(ChatEvent.CHAT_TOPICS, chatId, actorId);
        publish(ChatEvent.CHAT_UPDATED, chatId, actorId);
    }

    @Transactional(readOnly = true)
    public List<TopicView> list(UUID userId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, userId);
        requireForum(chat);
        List<ChatTopic> all = topics.findByChatId(chatId);
        UUID generalId = all.stream().filter(ChatTopic::isGeneral).map(ChatTopic::getId).findFirst().orElse(null);
        Map<UUID, Message> last = topics.findLastMessages(chatId, all);
        Instant generalRead = generalId == null ? null : topics.findReadAt(generalId, userId).orElse(null);
        Map<UUID, Long> unread = topics.countUnread(chatId, userId, generalId, me.getLastReadAt(), generalRead);
        Instant now = Instant.now();
        Map<UUID, Instant> muted = topics.mutedUntilByTopic(all.stream().map(ChatTopic::getId).toList(), userId);
        return all.stream()
                .map(t -> new TopicView(t, last.get(t.getId()), unread.getOrDefault(t.getId(), 0L),
                        activeMute(muted.get(t.getId()), now)))
                .toList();
    }

    @Transactional
    public TopicView create(UUID userId, UUID chatId, String title, Integer iconColor, String iconEmoji) {
        Chat chat = requireChat(chatId);
        requireParticipant(chatId, userId);
        requireForum(chat);
        ChatTopic topic = ChatTopic.create(chatId, requireTitle(title), iconColor, emojiOrThrow(iconEmoji), userId);
        topic = topics.save(topic);
        publish(ChatEvent.CHAT_TOPICS, chatId, userId);
        return new TopicView(topic, null, 0, null);
    }

    /** null-поля не меняются; пустой iconEmoji очищает эмодзи; closed=true закрывает, false открывает. */
    @Transactional
    public TopicView update(UUID userId, UUID chatId, UUID topicId, String title, Integer iconColor, String iconEmoji,
                            Boolean closed) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, userId);
        requireForum(chat);
        ChatTopic topic = requireTopic(chatId, topicId);
        if (topic.isGeneral()) throw ApiException.validation("the General topic cannot be changed");
        requireAuthorOrModerator(topic, me, userId);
        try {
            if (title != null) topic.rename(title);
            if (iconColor != null || iconEmoji != null) {
                topic.setIcon(iconColor != null ? iconColor : topic.getIconColor(),
                        iconEmoji != null ? iconEmoji : topic.getIconEmoji());
            }
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        if (closed != null) {
            if (closed) topic.close(Instant.now()); else topic.reopen();
        }
        topic = topics.save(topic);
        publish(ChatEvent.CHAT_TOPICS, chatId, userId);
        return new TopicView(topic, null, 0, null);
    }

    @Transactional
    public void delete(UUID userId, UUID chatId, UUID topicId) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, userId);
        requireForum(chat);
        ChatTopic topic = requireTopic(chatId, topicId);
        if (topic.isGeneral()) throw ApiException.validation("the General topic cannot be deleted");
        requireAuthorOrModerator(topic, me, userId);
        topics.deleteTopic(topic, Instant.now());
        publish(ChatEvent.CHAT_TOPICS, chatId, userId);
    }

    /**
     * #621: личный mute темы (любой участник форума, General тоже). muted=false снимает; muted=true без даты - "навсегда"
     * (+3650 дней); дата в прошлом - 400. События не рассылаются (настройка личная).
     */
    @Transactional
    public TopicView setMute(UUID userId, UUID chatId, UUID topicId, boolean muted, Instant mutedUntil) {
        Chat chat = requireChat(chatId);
        requireParticipant(chatId, userId);
        requireForum(chat);
        ChatTopic topic = requireTopic(chatId, topicId);
        Instant until = null;
        if (muted) {
            Instant now = Instant.now();
            until = mutedUntil != null ? mutedUntil : now.plus(java.time.Duration.ofDays(3650));
            if (!until.isAfter(now)) throw ApiException.validation("mutedUntil must be in the future");
        }
        topics.setMute(topicId, userId, until);
        return new TopicView(topic, null, 0, until);
    }

    private static Instant activeMute(Instant until, Instant now) {
        return until != null && until.isAfter(now) ? until : null;
    }

    /** Граница прочтения темы (до now); общий lastReadAt участника не меняется. */
    @Transactional
    public void markRead(UUID userId, UUID chatId, UUID topicId) {
        Chat chat = requireChat(chatId);
        requireParticipant(chatId, userId);
        requireForum(chat);
        ChatTopic topic = requireTopic(chatId, topicId);
        Instant now = Instant.now();
        topics.saveReadAt(topicId, userId, now);
        // #629: закрываем уведомления темы (SSE-снапшот) и будим другие устройства/участников
        topics.markNotificationsRead(userId, chatId, topicId, topic.isGeneral(), now);
        publish(ChatEvent.CHAT_READ, chatId, userId);
    }

    /**
     * Область ленты по {@code topicId} запроса. null — вся лента (совместимость со старыми клиентами);
     * id General — сообщения без темы; чужая/неизвестная тема или чат без форума — 400.
     */
    @Transactional(readOnly = true)
    public FeedScope resolveFeed(Chat chat, UUID topicId) {
        if (topicId == null) return FeedScope.ALL;
        if (!chat.isForum()) throw ApiException.validation("chat is not a forum");
        ChatTopic topic = topics.findById(topicId)
                .filter(t -> t.getChatId().equals(chat.getId()))
                .orElseThrow(() -> ApiException.validation("topicId does not belong to this chat"));
        return topic.isGeneral()
                ? new FeedScope(MessageRepository.TopicScope.GENERAL, null)
                : new FeedScope(MessageRepository.TopicScope.TOPIC, topic.getId());
    }

    /**
     * Отправка: кладёт сообщение в тему (до сохранения) и двигает {@code lastMessageAt}. Вне форума {@code topicId}
     * недопустим (400); без {@code topicId} в форуме — General (topic_id = null); в закрытую тему пишут
     * только автор темы и OWNER/ADMIN (иначе 403); чужой topicId — 400.
     */
    @Transactional
    public void routeMessage(Chat chat, ChatParticipant sender, UUID requestedTopicId, Message message) {
        if (!chat.isForum()) {
            if (requestedTopicId != null) throw ApiException.validation("chat is not a forum");
            return;
        }
        ChatTopic target;
        if (requestedTopicId == null) {
            target = topics.findGeneral(chat.getId()).orElse(null);
        } else {
            target = topics.findById(requestedTopicId)
                    .filter(t -> t.getChatId().equals(chat.getId()))
                    .orElseThrow(() -> ApiException.validation("topicId does not belong to this chat"));
        }
        if (target == null) return;
        if (target.isClosed() && !isModerator(sender) && !sender.getUserId().equals(target.getCreatedBy())) {
            throw ApiException.forbidden("topic is closed");
        }
        message.assignTopic(target.isGeneral() ? null : target.getId());
        topics.touchLastMessage(target.getId(), message.getCreatedAt());
    }

    /** #750: номер темы сообщения (message_thread_id Bot API); null — сообщение вне темы (General/не форум). */
    @Transactional(readOnly = true)
    public Long threadNumOf(Message message) {
        if (message.getTopicId() == null) return null;
        return topics.findById(message.getTopicId()).map(ChatTopic::getThreadNum).orElse(null);
    }

    /** Сообщения без маршрутизации (пересылка, служебные): в форуме двигают last_message_at General. */
    @Transactional
    public void touchGeneral(Chat chat, Instant at) {
        if (!chat.isForum()) return;
        topics.findGeneral(chat.getId()).ifPresent(g -> topics.touchLastMessage(g.getId(), at));
    }

    private void publish(String type, UUID chatId, UUID actorId) {
        eventPublisher.publishChatEvent(new ChatEvent(type, chatId, actorId, null, Instant.now()));
    }

    private static boolean isModerator(ChatParticipant p) {
        return p.isOwner() || p.isAdmin();
    }

    private static void requireAuthorOrModerator(ChatTopic topic, ChatParticipant me, UUID userId) {
        if (!isModerator(me) && !userId.equals(topic.getCreatedBy())) {
            throw ApiException.forbidden("only the topic author, the owner or an admin can do this");
        }
    }

    private static void requireForum(Chat chat) {
        if (!chat.isForum()) throw ApiException.validation("chat is not a forum");
    }

    private static String requireTitle(String title) {
        if (title == null || title.isBlank()) throw ApiException.validation("title must not be blank");
        if (title.trim().length() > ChatTopic.MAX_TITLE_LENGTH) {
            throw ApiException.validation("title must be at most " + ChatTopic.MAX_TITLE_LENGTH + " characters");
        }
        return title;
    }

    private static String emojiOrThrow(String emoji) {
        if (emoji != null && emoji.trim().length() > 32) throw ApiException.validation("iconEmoji must be at most 32 characters");
        return emoji;
    }

    private Chat requireChat(UUID chatId) {
        return chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
    }

    private ChatParticipant requireParticipant(UUID chatId, UUID userId) {
        return chatRepository.findParticipant(chatId, userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
    }

    private ChatTopic requireTopic(UUID chatId, UUID topicId) {
        return topics.findById(topicId).filter(t -> t.getChatId().equals(chatId))
                .orElseThrow(() -> ApiException.notFound("topic"));
    }
}
