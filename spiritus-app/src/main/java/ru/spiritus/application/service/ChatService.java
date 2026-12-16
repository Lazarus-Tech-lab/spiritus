package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatCachePort;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageMentionRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** ChatService: DIRECT (идемпотентно), GROUP, CHANNEL, SELF («Избранное»); участники, роли, настройки канала. */
@Service
public class ChatService {
    public record ChatView(Chat chat, List<ChatParticipant> participants, Message lastMessage, long unreadCount,
                           ParticipantRole myRole, UUID myFolderId, long mentionUnreadCount) {}
    public record ChatPage(List<ChatView> items, String nextCursor) {}

    private final ChatRepository chatRepository;
    private final UserRepository userRepository;
    private final MessageRepository messageRepository;
    private final ChatCachePort chatCachePort;
    private final MessageEventPublisher eventPublisher;
    private final MessageMentionRepository mentionRepository;

    public ChatService(ChatRepository chatRepository, UserRepository userRepository,
                       MessageRepository messageRepository, ChatCachePort chatCachePort,
                       MessageEventPublisher eventPublisher, MessageMentionRepository mentionRepository) {
        this.chatRepository = chatRepository;
        this.userRepository = userRepository;
        this.messageRepository = messageRepository;
        this.chatCachePort = chatCachePort;
        this.eventPublisher = eventPublisher;
        this.mentionRepository = mentionRepository;
    }

    /** #48: лёгкое chat.updated после коммита — участникам перечитать список/чат; в БД не пишется. */
    private void publishChatUpdated(UUID chatId, UUID actorId) {
        eventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_UPDATED, chatId, actorId, null, Instant.now()));
    }

    /** Ровно один SELF-чат пользователя; создаётся при регистрации. */
    @Transactional
    public ChatView createSelfChat(UUID userId) {
        var existing = chatRepository.findSelfChatIdByUserId(userId);
        if (existing.isPresent()) {
            return getChatView(userId, existing.get());
        }
        Chat chat = chatRepository.saveChat(Chat.createSelf(userId));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), userId, ParticipantRole.OWNER));
        return getChatView(userId, chat.getId());
    }

    @Transactional
    public ChatView createDirectChat(UUID creatorId, UUID otherUserId) {
        Objects.requireNonNull(otherUserId, "otherUserId");
        if (creatorId.equals(otherUserId)) {
            throw ApiException.validation("direct chat requires another participant");
        }
        userRepository.findById(otherUserId).orElseThrow(() -> ApiException.notFound("user"));
        var existingId = chatRepository.findDirectChatIdByPair(creatorId, otherUserId);
        if (existingId.isPresent()) {
            return getChatView(creatorId, existingId.get());
        }
        Chat chat = chatRepository.saveChat(Chat.createDirect(creatorId));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), otherUserId, ParticipantRole.MEMBER));
        chatCachePort.invalidateChatLists(List.of(creatorId, otherUserId));
        publishChatUpdated(chat.getId(), creatorId);
        return getChatView(creatorId, chat.getId());
    }

    /** SECRET-чат строго на двоих (E2EE): идемпотентно по паре, состав неизменяем. */
    @Transactional
    public ChatView createSecretChat(UUID creatorId, UUID otherUserId) {
        Objects.requireNonNull(otherUserId, "otherUserId");
        if (creatorId.equals(otherUserId)) {
            throw ApiException.validation("secret chat requires another participant");
        }
        userRepository.findById(otherUserId).orElseThrow(() -> ApiException.notFound("user"));
        var existingId = chatRepository.findSecretChatIdByPair(creatorId, otherUserId);
        if (existingId.isPresent()) {
            return getChatView(creatorId, existingId.get());
        }
        Chat chat = chatRepository.saveChat(Chat.createSecret(creatorId));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), otherUserId, ParticipantRole.MEMBER));
        chatCachePort.invalidateChatLists(List.of(creatorId, otherUserId));
        publishChatUpdated(chat.getId(), creatorId);
        return getChatView(creatorId, chat.getId());
    }

    @Transactional
    public ChatView createGroupChat(UUID creatorId, String title, Collection<UUID> participantIds) {
        if (title == null || title.isBlank()) {
            throw ApiException.validation("title must not be blank for GROUP chat");
        }
        Set<UUID> others = new LinkedHashSet<>();
        if (participantIds != null) {
            for (UUID id : participantIds) {
                if (id != null && !id.equals(creatorId)) others.add(id);
            }
        }
        if (others.isEmpty()) {
            throw ApiException.validation("group chat requires at least one other participant");
        }
        for (UUID id : others) {
            userRepository.findById(id).orElseThrow(() -> ApiException.notFound("user"));
        }
        Chat chat = chatRepository.saveChat(Chat.createGroup(title, creatorId));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        for (UUID id : others) {
            chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), id, ParticipantRole.MEMBER));
        }
        List<UUID> all = new ArrayList<>(others);
        all.add(creatorId);
        chatCachePort.invalidateChatLists(all);
        publishChatUpdated(chat.getId(), creatorId);
        return getChatView(creatorId, chat.getId());
    }

    /** Канал: владелец OWNER; указанные — ADMIN/POSTER (пишут), остальные SUBSCRIBER (только чтение); allowComments по умолчанию true. */
    @Transactional
    public ChatView createChannel(UUID creatorId, String title, Boolean allowComments,
                                  Collection<UUID> adminIds, Collection<UUID> posterIds, Collection<UUID> subscriberIds) {
        if (title == null || title.isBlank()) {
            throw ApiException.validation("title must not be blank for CHANNEL chat");
        }
        Map<UUID, ParticipantRole> others = new LinkedHashMap<>();
        // приоритет роли: ADMIN > POSTER > SUBSCRIBER при пересечении списков
        addWithRole(others, subscriberIds, ParticipantRole.SUBSCRIBER, creatorId, false);
        addWithRole(others, posterIds, ParticipantRole.POSTER, creatorId, true);
        addWithRole(others, adminIds, ParticipantRole.ADMIN, creatorId, true);
        for (UUID id : others.keySet()) {
            userRepository.findById(id).orElseThrow(() -> ApiException.notFound("user"));
        }
        Chat chat = chatRepository.saveChat(Chat.createChannel(title, creatorId, allowComments == null || allowComments));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        for (var entry : others.entrySet()) {
            chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), entry.getKey(), entry.getValue()));
        }
        List<UUID> all = new ArrayList<>(others.keySet());
        all.add(creatorId);
        chatCachePort.invalidateChatLists(all);
        publishChatUpdated(chat.getId(), creatorId);
        return getChatView(creatorId, chat.getId());
    }

    private void addWithRole(Map<UUID, ParticipantRole> target, Collection<UUID> ids,
                             ParticipantRole role, UUID creatorId, boolean overwrite) {
        if (ids == null) return;
        for (UUID id : ids) {
            if (id == null || id.equals(creatorId)) continue;
            if (overwrite) {
                target.put(id, role);
            } else {
                target.putIfAbsent(id, role);
            }
        }
    }

    @Transactional
    public ChatView createChat(UUID creatorId, ChatType type, String title, Boolean allowComments,
                               Collection<UUID> participantIds, Collection<UUID> posterIds, Collection<UUID> subscriberIds) {
        if (type == null) throw ApiException.validation("type must not be null");
        return switch (type) {
            case SELF -> throw ApiException.validation("SELF chat is created automatically at registration");
            case DIRECT -> {
                if (participantIds == null || participantIds.isEmpty()) {
                    throw ApiException.validation("participantIds must contain exactly one user for DIRECT chat");
                }
                List<UUID> ids = participantIds.stream().filter(Objects::nonNull).distinct().toList();
                if (ids.size() != 1) throw ApiException.validation("participantIds must contain exactly one user for DIRECT chat");
                yield createDirectChat(creatorId, ids.get(0));
            }
            case GROUP -> createGroupChat(creatorId, title, participantIds);
            case SECRET -> {
                if (participantIds == null || participantIds.isEmpty()) {
                    throw ApiException.validation("participantIds must contain exactly one user for SECRET chat");
                }
                List<UUID> ids = participantIds.stream().filter(Objects::nonNull).distinct().toList();
                if (ids.size() != 1) throw ApiException.validation("participantIds must contain exactly one user for SECRET chat");
                yield createSecretChat(creatorId, ids.get(0));
            }
            case CHANNEL -> createChannel(creatorId, title, allowComments, participantIds, posterIds, subscriberIds);
        };
    }

    @Transactional
    public ChatView addParticipant(UUID currentUserId, UUID chatId, UUID userId, ParticipantRole requestedRole) {
        Chat chat = requireChat(chatId);
        requireManageableGroupOrChannel(chat);
        requireOwner(currentUserId, chatId);
        ParticipantRole role = resolveAddRole(chat, requestedRole);
        userRepository.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        if (chatRepository.findParticipant(chatId, userId).isPresent()) {
            throw ApiException.validation("user is already a participant");
        }
        chatRepository.saveParticipant(ChatParticipant.create(chatId, userId, role));
        chat.touch(Instant.now());
        chatRepository.saveChat(chat);
        chatCachePort.invalidateChatList(userId);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    @Transactional
    public void removeParticipant(UUID currentUserId, UUID chatId, UUID userId) {
        Chat chat = requireChat(chatId);
        requireManageableGroupOrChannel(chat);
        requireOwner(currentUserId, chatId);
        ChatParticipant target = chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.notFound("participant"));
        if (userId.equals(chat.getCreatedBy())) {
            throw ApiException.validation("chat owner cannot be removed");
        }
        if (target.isOwner() && countOwners(chatId) <= 1) {
            throw ApiException.validation("cannot remove the last owner");
        }
        chatRepository.deleteParticipant(chatId, userId);
        chat.touch(Instant.now());
        chatRepository.saveChat(chat);
        chatCachePort.invalidateChatList(userId);
        // #48: событие получат оставшиеся участники и автор; удалённого уведомляем только через перечитку на переднем плане.
        publishChatUpdated(chatId, currentUserId);
    }

    /** Смена роли: канал — OWNER/ADMIN/POSTER/SUBSCRIBER, группа — OWNER/MEMBER; понизить последнего OWNER нельзя. */
    @Transactional
    public ChatView setParticipantRole(UUID currentUserId, UUID chatId, UUID userId, ParticipantRole newRole) {
        Chat chat = requireChat(chatId);
        requireManageableGroupOrChannel(chat);
        if (newRole == null) {
            throw ApiException.validation("role must not be null");
        }
        requireOwner(currentUserId, chatId);
        ChatParticipant target = chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.notFound("participant"));
        if (chat.isGroup()) {
            if (newRole != ParticipantRole.OWNER && newRole != ParticipantRole.MEMBER) {
                throw ApiException.validation("group roles are OWNER and MEMBER");
            }
        } else if (chat.isChannel()) {
            if (newRole != ParticipantRole.OWNER && newRole != ParticipantRole.ADMIN
                    && newRole != ParticipantRole.POSTER && newRole != ParticipantRole.SUBSCRIBER) {
                throw ApiException.validation("channel roles are OWNER, ADMIN, POSTER and SUBSCRIBER");
            }
        }
        if (target.isOwner() && newRole != ParticipantRole.OWNER && countOwners(chatId) <= 1) {
            throw ApiException.validation("cannot demote the last owner");
        }
        target.setRole(newRole);
        chatRepository.saveParticipant(target);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    /** Только OWNER канала: менять allowComments. */
    @Transactional
    public ChatView updateChannelSettings(UUID currentUserId, UUID chatId, Boolean allowComments) {
        Chat chat = requireChat(chatId);
        if (!chat.isChannel()) {
            throw ApiException.validation("channel settings are available only for CHANNEL chats");
        }
        if (allowComments == null) {
            throw ApiException.validation("allowComments must not be null");
        }
        ChatParticipant me = chatRepository.findParticipant(chatId, currentUserId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (!me.isOwner()) {
            throw ApiException.forbidden("only the channel owner can change settings");
        }
        chat.setAllowComments(allowComments);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    @Transactional(readOnly = true)
    public ChatPage listMyChats(UUID userId, String cursor, int limit) {
        int lim = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        Instant cursorUpdatedAt = null;
        UUID cursorId = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                String decoded = new String(Base64.getUrlDecoder().decode(cursor), java.nio.charset.StandardCharsets.UTF_8);
                String[] parts = decoded.split("\\|", 2);
                cursorUpdatedAt = Instant.parse(parts[0]);
                cursorId = parts.length > 1 && !parts[1].isBlank() ? UUID.fromString(parts[1]) : null;
            } catch (RuntimeException e) {
                throw ApiException.validation("invalid cursor");
            }
        }
        List<Chat> chats = chatRepository.findChatsByUserId(userId, cursorUpdatedAt, cursorId, lim + 1);
        boolean hasMore = chats.size() > lim;
        if (hasMore) chats = chats.subList(0, lim);

        // Батч-загрузка вместо N+1 на каждый чат (#12).
        List<UUID> chatIds = chats.stream().map(Chat::getId).toList();
        Map<UUID, List<ChatParticipant>> participantsByChat = chatRepository.findParticipantsByChatIds(chatIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(ChatParticipant::getChatId));
        Map<UUID, Message> lastByChat = messageRepository.findLastByChatIds(chatIds);
        Map<UUID, Long> unreadByChat = messageRepository.countUnreadByChatIds(userId, chatIds);
        List<UUID> mentionChatIds = chats.stream()
                .filter(c -> c.isGroup() || c.isChannel()).map(Chat::getId).toList();
        Map<UUID, Long> mentionsByChat = mentionChatIds.isEmpty()
                ? Map.of() : mentionRepository.countUnreadMentionsByChatIds(userId, mentionChatIds);

        List<ChatView> items = chats.stream().map(c -> {
            List<ChatParticipant> participants = participantsByChat.getOrDefault(c.getId(), List.of());
            Message last = lastByChat.get(c.getId());
            ChatParticipant mine = participants.stream()
                    .filter(p -> p.getUserId().equals(userId)).findFirst().orElse(null);
            long unread = unreadByChat.getOrDefault(c.getId(), 0L);
            long mentions = mentionsByChat.getOrDefault(c.getId(), 0L);
            return new ChatView(c, participants, last, unread,
                    mine == null ? null : mine.getRole(), mine == null ? null : mine.getChatFolderId(), mentions);
        }).toList();

        String nextCursor = null;
        if (hasMore && !chats.isEmpty()) {
            Chat last = chats.get(chats.size() - 1);
            nextCursor = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((last.getUpdatedAt().toString() + "|" + last.getId()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        return new ChatPage(items, nextCursor);
    }

    @Transactional(readOnly = true)
    public ChatView getChat(UUID currentUserId, UUID chatId) {
        return getChatView(currentUserId, chatId);
    }

    private ChatView getChatView(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant mine = chatRepository.findParticipant(chatId, currentUserId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        List<ChatParticipant> participants = chatRepository.findParticipants(chatId);
        Message last = messageRepository.findLastByChatId(chatId).orElse(null);
        long unread = messageRepository.countUnread(chatId, currentUserId, mine.getLastReadAt());
        // #27: упоминания только в группах/каналах — в парах счётчик всегда 0.
        long mentions = (chat.isGroup() || chat.isChannel())
                ? mentionRepository.countUnreadMentions(chatId, currentUserId, mine.getLastReadAt()) : 0;
        return new ChatView(chat, participants, last, unread, mine.getRole(), mine.getChatFolderId(), mentions);
    }

    private long countOwners(UUID chatId) {
        return chatRepository.findParticipants(chatId).stream()
                .filter(ChatParticipant::isOwner)
                .count();
    }

    private ParticipantRole resolveAddRole(Chat chat, ParticipantRole requestedRole) {
        if (chat.isGroup()) {
            if (requestedRole == null) return ParticipantRole.MEMBER;
            if (requestedRole == ParticipantRole.MEMBER || requestedRole == ParticipantRole.OWNER) return requestedRole;
            throw ApiException.validation("group roles are OWNER and MEMBER");
        }
        // CHANNEL
        if (requestedRole == null) return ParticipantRole.SUBSCRIBER;
        if (requestedRole == ParticipantRole.ADMIN || requestedRole == ParticipantRole.POSTER
                || requestedRole == ParticipantRole.SUBSCRIBER) {
            return requestedRole;
        }
        throw ApiException.validation("channel participants can be added as ADMIN, POSTER or SUBSCRIBER");
    }

    private Chat requireChat(UUID chatId) {
        return chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
    }

    private void requireManageableGroupOrChannel(Chat chat) {
        if (chat.isDirect() || chat.isSelf() || chat.isSecret()) {
            throw ApiException.validation("participants cannot be changed in DIRECT, SELF and SECRET chats");
        }
    }

    private void requireOwner(UUID currentUserId, UUID chatId) {
        ChatParticipant p = chatRepository.findParticipant(chatId, currentUserId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (!p.isOwner()) throw ApiException.forbidden("only the chat owner can manage participants");
    }
}
