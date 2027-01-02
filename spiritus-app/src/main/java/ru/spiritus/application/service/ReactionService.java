package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageReactionRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.MessageReaction;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.User;
import ru.spiritus.application.exception.ApiException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Реакции на сообщения (#9). Ставить может любой участник чата (в канале — и подписчик),
 * одна реакция на пользователя: новая заменяет прежнюю, та же — снимается клиентом через DELETE.
 * После коммита публикуется ChatEvent message.reactions — клиенты перечитывают сообщение.
 */
@Service
public class ReactionService {
    private final MessageRepository messageRepository;
    private final ChatRepository chatRepository;
    private final MessageReactionRepository reactionRepository;
    private final UserRepository userRepository;
    private final MessageEventPublisher eventPublisher;

    public ReactionService(MessageRepository messageRepository, ChatRepository chatRepository,
                           MessageReactionRepository reactionRepository, UserRepository userRepository,
                           MessageEventPublisher eventPublisher) {
        this.messageRepository = messageRepository;
        this.chatRepository = chatRepository;
        this.reactionRepository = reactionRepository;
        this.userRepository = userRepository;
        this.eventPublisher = eventPublisher;
    }

    private ChatRestrictionPolicy restrictions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestrictions(ChatRestrictionPolicy restrictions) { this.restrictions = restrictions; }

    /** Сводка по эмодзи: сколько поставили и есть ли среди них текущий пользователь. */
    /**
     * #408: [userIds] — кто поставил эту реакцию (свежие первыми), только если на сообщении всего не больше
     * [AVATAR_LIMIT] поставивших и это не пост канала (там реакции анонимны, #404); иначе пусто — клиент показывает число.
     */
    public record ReactionSummary(String emoji, long count, boolean mine, List<UUID> userIds) {
        public ReactionSummary(String emoji, long count, boolean mine) { this(emoji, count, mine, List.of()); }
    }

    /** #408: при скольких поставивших (всего на сообщении) клиент показывает аватарки вместо числа. */
    public static final int AVATAR_LIMIT = 3;

    @Transactional
    public Message react(UUID userId, UUID chatId, UUID messageId, String emoji) {
        Message message = requireReactable(userId, chatId, messageId);
        String normalized;
        try {
            normalized = MessageReaction.normalizeEmoji(emoji);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        var existing = reactionRepository.find(messageId, userId);
        if (existing.isPresent() && existing.get().getEmoji().equals(normalized)) {
            return message; // уже стоит — идемпотентно, без события
        }
        reactionRepository.save(MessageReaction.create(messageId, userId, normalized));
        publish(chatId, eventActor(message, userId), messageId);
        publishToBots(message, userId, existing.map(MessageReaction::getEmoji).orElse(null), normalized);
        return message;
    }

    @Transactional
    public Message unreact(UUID userId, UUID chatId, UUID messageId) {
        Message message = requireReactable(userId, chatId, messageId);
        var existing = reactionRepository.find(messageId, userId);
        if (existing.isPresent()) {
            reactionRepository.delete(messageId, userId);
            publish(chatId, eventActor(message, userId), messageId);
            publishToBots(message, userId, existing.get().getEmoji(), null);
        }
        return message;
    }

    public List<ReactionSummary> summary(UUID messageId, UUID viewerId) {
        return summaries(List.of(messageId), viewerId).getOrDefault(messageId, List.of());
    }

    /** Строка «кто поставил реакцию» (#59): пользователь + его эмодзи, свежие сверху. */
    public record ReactedUser(UUID userId, String displayName, String username, String avatarUrl,
                              String emoji, Instant createdAt) {}

    /** Доступ — как у чтения сообщений: участник чата (в канале — подписчик); чужое сообщение → 404. */
    @Transactional(readOnly = true)
    public List<ReactedUser> reactedUsers(UUID viewerId, UUID chatId, UUID messageId) {
        var chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        var viewer = chatRepository.findParticipant(chatId, viewerId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(chatId))
                .orElseThrow(() -> ApiException.notFound("message"));
        // #404: реакции на пост канала анонимны — кто поставил, видят только владелец и администраторы
        if (chat.isChannel() && message.getParentMessageId() == null && !viewer.isOwner() && !viewer.isAdmin()) {
            throw ApiException.forbidden("channel post reactions are anonymous");
        }
        if (message.isDeleted()) return List.of(); // как сводка в MessageResponse: у удалённого реакций нет
        List<MessageReaction> reactions = reactionRepository.findByMessageId(messageId);
        if (reactions.isEmpty()) return List.of();
        Map<UUID, User> users = userRepository
                .findAllById(reactions.stream().map(MessageReaction::getUserId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(User::getId, Function.identity()));
        return reactions.stream()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .map(r -> {
                    User u = users.get(r.getUserId());
                    if (u == null) return null; // пользователь удалён — строку пропускаем
                    return new ReactedUser(u.getId(), contacts == null ? u.getDisplayName() : contacts.nameFor(viewerId, u), u.getUsername(),
                            avatarUrl(viewerId, u), r.getEmoji(), r.getCreatedAt());
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private String avatarUrl(UUID viewerId, User user) {
        String own = contacts == null ? null : contacts.avatarUrlFor(viewerId, user.getId());
        if (own != null) return own;
        return avatarPrivacy == null ? ru.spiritus.web.mapper.ApiMapper.avatarUrlOf(user) : avatarPrivacy.avatarUrlFor(viewerId, user);
    }

    /** #332: фото — с учётом приватности для зрителя (в юнит-тестах сервиса не задано — как раньше). */
    private AvatarPrivacyService avatarPrivacy;
    private ContactOverrideService contacts;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setContacts(@org.springframework.context.annotation.Lazy ContactOverrideService s) { this.contacts = s; }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAvatarPrivacy(@org.springframework.context.annotation.Lazy AvatarPrivacyService s) { this.avatarPrivacy = s; }

    /** Сводки сразу для страницы ленты. */
    public Map<UUID, List<ReactionSummary>> summaries(Collection<UUID> messageIds, UUID viewerId) {
        Map<UUID, List<MessageReaction>> byMessage = reactionRepository.findByMessageIds(messageIds).stream()
                .collect(Collectors.groupingBy(MessageReaction::getMessageId, LinkedHashMap::new, Collectors.toList()));
        // #408: аватарки — только у сообщений с ≤ AVATAR_LIMIT поставивших и не у постов канала (сообщения и чаты — пачкой)
        java.util.Set<UUID> small = byMessage.entrySet().stream()
                .filter(e -> e.getValue().stream().map(MessageReaction::getUserId).distinct().count() <= AVATAR_LIMIT)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        java.util.Set<UUID> withUsers = new java.util.HashSet<>();
        if (!small.isEmpty()) {
            Map<UUID, Boolean> channelByChat = new java.util.HashMap<>();
            for (Message m : messageRepository.findAllById(small)) {
                boolean channel = channelByChat.computeIfAbsent(m.getChatId(),
                        id -> chatRepository.findChatById(id).map(c -> c.isChannel()).orElse(false));
                if (!(channel && m.getParentMessageId() == null)) withUsers.add(m.getId());
            }
        }
        return byMessage.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> summarize(e.getValue(), viewerId, withUsers.contains(e.getKey()))));
    }

    /** Порядок — по числу (больше — левее), при равенстве — кто раньше появился. */
    static List<ReactionSummary> summarize(List<MessageReaction> reactions, UUID viewerId) {
        return summarize(reactions, viewerId, false);
    }

    static List<ReactionSummary> summarize(List<MessageReaction> reactions, UUID viewerId, boolean withUsers) {
        Map<String, long[]> counts = new LinkedHashMap<>();
        Map<String, Boolean> mine = new LinkedHashMap<>();
        reactions.stream()
                .sorted((a, b) -> a.getCreatedAt().compareTo(b.getCreatedAt()))
                .forEach(r -> {
                    counts.computeIfAbsent(r.getEmoji(), k -> new long[1])[0]++;
                    if (r.getUserId().equals(viewerId)) mine.put(r.getEmoji(), true);
                });
        List<ReactionSummary> out = new ArrayList<>();
        counts.forEach((emoji, c) -> out.add(new ReactionSummary(emoji, c[0], mine.getOrDefault(emoji, false),
                !withUsers ? List.of() : reactions.stream().filter(r -> r.getEmoji().equals(emoji))
                        .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                        .map(MessageReaction::getUserId).distinct().limit(AVATAR_LIMIT).toList())));
        out.sort((a, b) -> Long.compare(b.count(), a.count())); // стабильная сортировка сохраняет порядок появления
        return out;
    }

    private Message requireReactable(UUID userId, UUID chatId, UUID messageId) {
        var chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (restrictions != null) restrictions.require(chat, userId, ru.spiritus.domain.ChatRestriction.Kind.MESSAGE); // #752
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(chatId))
                .filter(m -> !m.isExpired(Instant.now()))
                .orElseThrow(() -> ApiException.notFound("message"));
        if (message.isDeleted()) {
            throw ApiException.validation("cannot react to a deleted message");
        }
        return message;
    }

    /**
     * #408: в событии message.reactions на пост канала — не тот, кто поставил реакцию (уходит всем подписчикам и
     * раскрывал бы анонимные реакции, #404), а автор поста. Клиенты по событию лишь перечитывают сообщение.
     */
    private UUID eventActor(Message message, UUID reactorId) {
        if (message.getParentMessageId() != null) return reactorId;
        boolean channel = chatRepository.findChatById(message.getChatId()).map(c -> c.isChannel()).orElse(false);
        return channel ? message.getSenderId() : reactorId;
    }

    private void publish(UUID chatId, UUID userId, UUID messageId) {
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_REACTIONS, chatId, userId, messageId, Instant.now()));
    }

    // ---- #749: message_reaction для ботов ----

    private ru.spiritus.application.port.out.BotRepository botRepository;
    private ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBotUpdates(ru.spiritus.application.port.out.BotRepository botRepository,
                       ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher) {
        this.botRepository = botRepository;
        this.botUpdatePublisher = botUpdatePublisher;
    }

    private record ChatBots(List<UUID> recipients, boolean group) {}

    /** Получатели: бот-собеседник в DIRECT или бот-администратор GROUP; каналы и системные аккаунты — нет. Без кеша. */
    private ChatBots chatBots(UUID chatId) {
        var chat = chatRepository.findChatById(chatId).orElse(null);
        List<UUID> list = new ArrayList<>();
        boolean group = chat != null && chat.isGroup();
        if (chat != null && (chat.isDirect() || group)) {
            for (var p : chatRepository.findParticipants(chatId)) {
                UUID uid = p.getUserId();
                if (!botRepository.isBot(uid) || uid.equals(SystemAccount.ID) || uid.equals(ru.spiritus.domain.BotFather.ID)) continue;
                if (group && !(p.getRole() == ru.spiritus.domain.ParticipantRole.OWNER
                        || p.getRole() == ru.spiritus.domain.ParticipantRole.ADMIN)) continue;
                list.add(uid);
            }
        }
        return new ChatBots(List.copyOf(list), group);
    }

    /** После коммита, в try/catch: сбой брокера не роняет реакцию. Реакции самих ботов не доставляются. */
    private void publishToBots(Message message, UUID reactorId, String oldEmoji, String newEmoji) {
        var bots = botRepository;
        var publisher = botUpdatePublisher;
        if (bots == null || publisher == null || message.getChatSeq() == null) return;
        try {
            if (bots.isBot(reactorId)) return;
            ChatBots cb = chatBots(message.getChatId());
            if (cb.recipients().isEmpty()) return;
            String type = cb.group() ? "GROUP" : "DIRECT";
            Instant now = Instant.now();
            List<ru.spiritus.application.port.out.BotUpdatePublisher.ReactionUpdate> updates = cb.recipients().stream()
                    .filter(b -> !b.equals(reactorId))
                    .map(b -> new ru.spiritus.application.port.out.BotUpdatePublisher.ReactionUpdate(b, message.getChatId(),
                            type, message.getId(), message.getChatSeq(), reactorId, oldEmoji, newEmoji, now))
                    .toList();
            if (updates.isEmpty()) return;
            Runnable task = () -> {
                for (var u : updates) {
                    try {
                        publisher.publishMessageReaction(u);
                    } catch (RuntimeException e) {
                        org.slf4j.LoggerFactory.getLogger(ReactionService.class)
                                .warn("failed to publish bot.update.message_reaction for chat {}: {}", u.chatId(), e.getMessage());
                    }
                }
            };
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override public void afterCommit() { task.run(); }
                        });
            } else {
                task.run();
            }
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(ReactionService.class).warn("bot reaction routing failed: {}", e.getMessage());
        }
    }
}
