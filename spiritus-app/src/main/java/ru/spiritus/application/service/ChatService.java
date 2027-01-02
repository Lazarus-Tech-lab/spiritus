package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.spiritus.application.exception.ApiException;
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
import java.util.HashMap;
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
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ChatService.class);
    /** #254: не больше стольких закреплённых чатов на пользователя. */
    public static final int MAX_PINNED_CHATS = 10;
    public record ChatView(Chat chat, List<ChatParticipant> participants, Message lastMessage, long unreadCount,
                           ParticipantRole myRole, UUID myFolderId, long mentionUnreadCount,
                           ChatParticipant mine, Message pinnedMessage) {}
    public record ChatPage(List<ChatView> items, String nextCursor) {}

    private final ChatRepository chatRepository;
    private final UserRepository userRepository;
    private final MessageRepository messageRepository;
    private final MessageEventPublisher eventPublisher;
    private final MessageMentionRepository mentionRepository;
    private final ru.spiritus.application.port.out.AttachmentRepository attachmentRepository;
    private final ru.spiritus.application.port.out.FileStorage fileStorage;
    private final ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository;
    private final MessageService messageService;

    public ChatService(ChatRepository chatRepository, UserRepository userRepository,
                       MessageRepository messageRepository,
                       MessageEventPublisher eventPublisher, MessageMentionRepository mentionRepository,
                       ru.spiritus.application.port.out.AttachmentRepository attachmentRepository,
                       ru.spiritus.application.port.out.FileStorage fileStorage,
                       ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository,
                       MessageService messageService) {
        this.chatInviteRepository = chatInviteRepository;
        this.messageService = messageService;
        this.chatRepository = chatRepository;
        this.userRepository = userRepository;
        this.messageRepository = messageRepository;
        this.eventPublisher = eventPublisher;
        this.mentionRepository = mentionRepository;
        this.attachmentRepository = attachmentRepository;
        this.fileStorage = fileStorage;
    }

    private ru.spiritus.application.port.out.BotRepository botRepository;
    private ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBotUpdates(ru.spiritus.application.port.out.BotRepository botRepository,
                       ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher) {
        this.botRepository = botRepository;
        this.botUpdatePublisher = botUpdatePublisher;
    }

    private ru.spiritus.application.port.out.ChatBanRepository banRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBans(ru.spiritus.application.port.out.ChatBanRepository banRepository) {
        this.banRepository = banRepository;
    }

    private ru.spiritus.application.port.out.ChatRestrictionRepository restrictionRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestrictionRepository(ru.spiritus.application.port.out.ChatRestrictionRepository restrictionRepository) {
        this.restrictionRepository = restrictionRepository;
    }

    /** #748: у пользователя действующий бан в чате — вступать/принимать приглашение нельзя (403). Истёкший бан снимается. */
    public void requireNotBanned(UUID chatId, UUID userId) {
        var repo = banRepository;
        if (repo == null) return;
        var ban = repo.find(chatId, userId).orElse(null);
        if (ban == null) return;
        if (ban.isActive(Instant.now())) throw ApiException.forbidden("user is banned in this chat");
        repo.delete(chatId, userId);
    }

    /** #748: пользователь вступил (ссылка/приглашение) — chat_member / my_chat_member ботам после коммита. */
    public void notifyJoined(UUID chatId, UUID userId, ParticipantRole role) {
        publishMyChatMember(chatId, userId, userId, null, role);
    }

    /** #757: боты-админы чата — один запрос по ролям; isBot — кеш в памяти. */
    private List<UUID> findBotAdmins(UUID chatId) {
        var bots = botRepository;
        if (bots == null) return List.of();
        return chatRepository.findAdminUserIds(chatId).stream().filter(bots::isBot).toList();
    }

    /** #698: бот добавлен или сменил роль (oldRole == null — вступил) — my_chat_member после коммита. */
    private void publishMyChatMember(UUID chatId, UUID userId, UUID actorId, ParticipantRole oldRole, ParticipantRole newRole) {
        publishMyChatMember(chatId, userId, actorId, oldRole == null ? BotUpdateRouting.LEFT : BotUpdateRouting.status(oldRole),
                BotUpdateRouting.status(newRole));
    }

    private void publishMyChatMemberBulk(UUID chatId, UUID userId, UUID actorId, ParticipantRole role, List<UUID> botAdmins) {
        publishMyChatMember(chatId, userId, actorId, BotUpdateRouting.LEFT, BotUpdateRouting.status(role), botAdmins);
    }

    private void publishMyChatMemberRemoved(UUID chatId, UUID userId, UUID actorId, ParticipantRole oldRole, String newStatus) {
        publishMyChatMember(chatId, userId, actorId, BotUpdateRouting.status(oldRole), newStatus);
    }

    private void publishMyChatMember(UUID chatId, UUID userId, UUID actorId, String oldStatus, String newStatus) {
        publishMyChatMember(chatId, userId, actorId, oldStatus, newStatus, null);
    }

    /** #757: botAdmins — заранее найденные боты-админы чата (массовое добавление); null — запросить. */
    private void publishMyChatMember(UUID chatId, UUID userId, UUID actorId, String oldStatus, String newStatus,
                                     List<UUID> botAdmins) {
        publishMyChatMember(chatId, userId, actorId, oldStatus, newStatus, botAdmins, null);
    }

    /** #752: restrictions — действующие права при статусе restricted (иначе null). */
    private void publishMyChatMember(UUID chatId, UUID userId, UUID actorId, String oldStatus, String newStatus,
                                     List<UUID> botAdmins,
                                     ru.spiritus.application.port.out.BotUpdatePublisher.Permissions restrictions) {
        messageService.invalidateChatBots(chatId);
        var bots = botRepository;
        var publisher = botUpdatePublisher;
        if (bots == null || publisher == null) return;
        if (userId.equals(ru.spiritus.domain.SystemAccount.ID) || userId.equals(ru.spiritus.domain.BotFather.ID)) return;
        List<ru.spiritus.application.port.out.BotUpdatePublisher.ChatMemberUpdate> updates = new ArrayList<>();
        boolean botSelf = bots.isBot(userId);
        if (botSelf) {
            updates.add(new ru.spiritus.application.port.out.BotUpdatePublisher.ChatMemberUpdate(
                    chatId, userId, actorId, oldStatus, newStatus, Instant.now(), userId, restrictions));
        } else if (!Objects.equals(oldStatus, newStatus)) {
            // #748: chat_member — ботам-админам чата
            for (UUID botId : botAdmins != null ? botAdmins : findBotAdmins(chatId)) {
                if (botId.equals(ru.spiritus.domain.SystemAccount.ID) || botId.equals(ru.spiritus.domain.BotFather.ID)) continue;
                updates.add(new ru.spiritus.application.port.out.BotUpdatePublisher.ChatMemberUpdate(
                        chatId, botId, actorId, oldStatus, newStatus, Instant.now(), userId, restrictions));
            }
        }
        if (updates.isEmpty()) return;
        Runnable task = () -> {
            for (var update : updates) {
                try {
                    if (botSelf) publisher.publishMyChatMember(update); else publisher.publishChatMember(update);
                } catch (RuntimeException e) {
                    log.warn("failed to publish bot.update member event for chat {}: {}", chatId, e.getMessage());
                }
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { task.run(); }
            });
        } else {
            task.run();
        }
    }

    /** #48: лёгкое chat.updated после коммита — участникам перечитать список/чат; в БД не пишется. */
    private void publishChatUpdated(UUID chatId, UUID actorId) {
        eventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_UPDATED, chatId, actorId, null, Instant.now()));
    }

    /** #605: chat.updated с явными получателями — для удаления/выхода, когда участников в БД к публикации уже нет. */
    private void publishChatUpdated(UUID chatId, UUID actorId, List<UUID> recipientIds) {
        eventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_UPDATED, chatId, actorId, null, Instant.now(), recipientIds));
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
            requireMayJoinGroups(userRepository.findById(id).orElseThrow(() -> ApiException.notFound("user")));
        }
        Chat chat = chatRepository.saveChat(Chat.createGroup(title, creatorId));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        for (UUID id : others) {
            chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), id, ParticipantRole.MEMBER));
        }
        List<UUID> botAdmins = findBotAdmins(chat.getId());
        for (UUID id : others) publishMyChatMemberBulk(chat.getId(), id, creatorId, ParticipantRole.MEMBER, botAdmins);
        List<UUID> all = new ArrayList<>(others);
        all.add(creatorId);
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
        // #53: POSTER упразднён; posterIds от старых клиентов трактуем как ADMIN
        addWithRole(others, posterIds, ParticipantRole.ADMIN, creatorId, true);
        addWithRole(others, adminIds, ParticipantRole.ADMIN, creatorId, true);
        for (UUID id : others.keySet()) {
            requireMayJoinGroups(userRepository.findById(id).orElseThrow(() -> ApiException.notFound("user")));
        }
        Chat chat = chatRepository.saveChat(Chat.createChannel(title, creatorId, allowComments == null || allowComments));
        chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), creatorId, ParticipantRole.OWNER));
        for (var entry : others.entrySet()) {
            chatRepository.saveParticipant(ChatParticipant.create(chat.getId(), entry.getKey(), entry.getValue()));
        }
        List<UUID> botAdmins = findBotAdmins(chat.getId());
        for (var entry : others.entrySet()) {
            publishMyChatMemberBulk(chat.getId(), entry.getKey(), creatorId, entry.getValue(), botAdmins);
        }
        List<UUID> all = new ArrayList<>(others.keySet());
        all.add(creatorId);
        publishChatUpdated(chat.getId(), creatorId);
        return getChatView(creatorId, chat.getId());
    }

    /** #698: бота с выключенным can_join_groups нельзя добавить в группу/канал — и при создании чата. */
    private void requireMayJoinGroups(ru.spiritus.domain.User user) {
        if (!user.isBot() || botRepository == null) return;
        var bot = botRepository.findByUserId(user.getId());
        if (bot.isPresent() && !bot.get().isCanJoinGroups()) throw ApiException.forbidden("bot can't be added to groups");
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
        var invited = userRepository.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        if (userId.equals(currentUserId) || chatRepository.findParticipant(chatId, userId).isPresent()) {
            throw ApiException.conflict("user is already a participant");
        }
        requireNotBanned(chatId, userId);
        if (invited.isBot() && botRepository != null) {
            var bot = botRepository.findByUserId(userId).orElse(null);
            if (bot != null) {
                // #698: бота подтверждать некому — добавляется сразу (как в Telegram), если владелец разрешил группы.
                if (!bot.isCanJoinGroups()) throw ApiException.forbidden("bot can't be added to groups");
                chatRepository.saveParticipant(ChatParticipant.create(chatId, userId, role));
                chat.touch(Instant.now());
                chatRepository.saveChat(chat);
                publishChatUpdated(chatId, currentUserId);
                publishMyChatMember(chatId, userId, currentUserId, null, role);
                return getChatView(currentUserId, chatId);
            }
        }
        // #53: участник не создаётся — вступает приглашённый сам.
        // #572: приглашение адресное — карточка в личке (MessageResponse.invite), общая ссылка не создаётся;
        // body — только название чата (запасной текст для пуша/превью/старых клиентов), подпись локализует клиент.
        var invite = chatInviteRepository.findByChatIdAndUserId(chatId, userId)
                .map(existing -> { existing.refresh(role, currentUserId); return existing; })
                .orElseGet(() -> ru.spiritus.domain.ChatInvite.create(chatId, userId, currentUserId, role));
        ChatView dm = createDirectChat(currentUserId, userId);
        String title = chat.getTitle() == null || chat.getTitle().isBlank() ? "—" : chat.getTitle();
        Message card = messageService.sendMessage(currentUserId, dm.chat().getId(), title,
                null, null, null, null);
        UUID previousCard = invite.getMessageId();
        invite.attachMessage(card.getId());
        chatInviteRepository.save(invite);
        // Повторное приглашение: у старой карточки invite становится null — обновляем её у обоих.
        if (previousCard != null && !previousCard.equals(card.getId())) {
            eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, dm.chat().getId(),
                    currentUserId, previousCard, Instant.now()));
        }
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
        publishMyChatMemberRemoved(chatId, userId, currentUserId, target.getRole(), BotUpdateRouting.KICKED);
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
                    && newRole != ParticipantRole.SUBSCRIBER) {
                throw ApiException.validation("channel roles are OWNER, ADMIN and SUBSCRIBER");
            }
        }
        if (target.isOwner() && newRole != ParticipantRole.OWNER && countOwners(chatId) <= 1) {
            throw ApiException.validation("cannot demote the last owner");
        }
        ParticipantRole previousRole = target.getRole();
        target.setRole(newRole);
        chatRepository.saveParticipant(target);
        if (previousRole != newRole) publishMyChatMember(chatId, userId, currentUserId, previousRole, newRole);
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

        // #7: закреплённые чаты всегда сверху первой страницы; пагинация дальше идёт как раньше.
        List<Chat> pinnedChats = List.of();
        if (cursorUpdatedAt == null) {
            pinnedChats = chatRepository.findPinnedChatsByUserId(userId);
            Set<UUID> pinnedIds = pinnedChats.stream().map(Chat::getId).collect(java.util.stream.Collectors.toSet());
            chats = chats.stream().filter(c -> !pinnedIds.contains(c.getId())).toList();
        }
        List<Chat> allChats = new ArrayList<>(pinnedChats);
        allChats.addAll(chats);

        // Батч-загрузка вместо N+1 на каждый чат (#12).
        List<UUID> chatIds = allChats.stream().map(Chat::getId).toList();
        Map<UUID, List<ChatParticipant>> participantsByChat = chatRepository.findParticipantsByChatIds(chatIds).stream()
                .collect(java.util.stream.Collectors.groupingBy(ChatParticipant::getChatId));
        Map<UUID, Message> lastByChat = messageRepository.findLastByChatIds(chatIds);
        Map<UUID, Long> unreadByChat = new HashMap<>(messageRepository.countUnreadByChatIds(userId,
                allChats.stream().filter(c -> !c.isForum()).map(Chat::getId).toList()));
        // #629: форум — сумма непрочитанных по темам (одним батч-запросом)
        unreadByChat.putAll(messageRepository.countUnreadForumByChatIds(userId,
                allChats.stream().filter(Chat::isForum).map(Chat::getId).toList()));
        Map<UUID, Message> pinnedByChat = messageRepository.findPinnedMessagesByChatIds(chatIds);
        List<UUID> mentionChatIds = allChats.stream()
                .filter(c -> c.isGroup() || c.isChannel()).map(Chat::getId).toList();
        Map<UUID, Long> mentionsByChat = new HashMap<>(mentionChatIds.isEmpty()
                ? Map.of() : mentionRepository.countUnreadMentionsByChatIds(userId,
                        allChats.stream().filter(c -> (c.isGroup() || c.isChannel()) && !c.isForum()).map(Chat::getId).toList()));
        // #677: упоминания форума — по прочтению тем, как и счётчик сообщений
        mentionsByChat.putAll(mentionRepository.countUnreadForumMentionsByChatIds(userId,
                allChats.stream().filter(Chat::isForum).map(Chat::getId).toList()));

        List<ChatView> items = allChats.stream().map(c -> {
            List<ChatParticipant> participants = participantsByChat.getOrDefault(c.getId(), List.of());
            Message last = lastByChat.get(c.getId());
            ChatParticipant mine = participants.stream()
                    .filter(p -> p.getUserId().equals(userId)).findFirst().orElse(null);
            long unread = unreadByChat.getOrDefault(c.getId(), 0L);
            long mentions = mentionsByChat.getOrDefault(c.getId(), 0L);
            return new ChatView(c, participants, last, unread,
                    mine == null ? null : mine.getRole(), mine == null ? null : mine.getChatFolderId(), mentions,
                    mine, pinnedByChat.get(c.getId()));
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
        long unread = chat.isForum()
                ? messageRepository.countUnreadForumByChatIds(currentUserId, List.of(chatId)).getOrDefault(chatId, 0L)
                : messageRepository.countUnread(chatId, currentUserId, mine.getLastReadAt());
        // #27: упоминания только в группах/каналах — в парах счётчик всегда 0.
        long mentions = chat.isForum()
                ? mentionRepository.countUnreadForumMentionsByChatIds(currentUserId, List.of(chatId)).getOrDefault(chatId, 0L)
                : (chat.isGroup() || chat.isChannel())
                ? mentionRepository.countUnreadMentions(chatId, currentUserId, mine.getLastReadAt()) : 0;
        Message pinned = messageRepository.findPinnedMessage(chatId).orElse(null);
        return new ChatView(chat, participants, last, unread, mine.getRole(), mine.getChatFolderId(), mentions, mine, pinned);
    }

    // ---- #7/#85: настройки чата на пользователя, закрепление, очистка истории ----

    private ChatParticipant requireParticipant(UUID chatId, UUID userId) {
        return chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
    }

    /** В GROUP/CHANNEL модерируют OWNER/ADMIN; в DIRECT/SECRET/SELF — любой участник. */
    private void requireCanModerate(Chat chat, ChatParticipant me) {
        if (chat.isGroup() || chat.isChannel()) {
            if (!me.isOwner() && !me.isAdmin()) {
                throw ApiException.forbidden("only the chat owner or admin can do that");
            }
        }
    }

    // ---- #82: описание и аватарка групповых чатов и каналов ----

    /** Публичная аватарка чата без авторизации: 404, если аватарки нет; storageKey наружу не отдаём. */
    @Transactional(readOnly = true)
    public UserService.PublicAvatar getPublicChatAvatar(UUID chatId) {
        Chat chat = requireChat(chatId);
        String key = chat.getAvatarStorageKey();
        if (key == null || key.isBlank()) {
            throw ApiException.notFound("chat avatar");
        }
        try {
            return new UserService.PublicAvatar(fileStorage.get(key), UserService.contentTypeOf(key));
        } catch (RuntimeException e) {
            throw ApiException.notFound("chat avatar");
        }
    }

    private Chat requireModeratableGroupOrChannel(UUID chatId) {
        Chat chat = requireChat(chatId);
        if (!chat.isGroup() && !chat.isChannel()) {
            throw ApiException.validation("chat profile is available only for GROUP and CHANNEL chats");
        }
        return chat;
    }

    /** #82: описание чата (пустая строка очищает); GROUP/CHANNEL — только OWNER/ADMIN. */
    @Transactional
    public ChatView updateChatProfile(UUID currentUserId, UUID chatId, String description) {
        Chat chat = requireModeratableGroupOrChannel(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        if (description != null) {
            String trimmed = description.trim();
            if (trimmed.length() > 255) {
                throw ApiException.validation("description must be at most 255 characters");
            }
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isISOControl(trimmed.charAt(i))) {
                    throw ApiException.validation("description must not contain control characters");
                }
            }
        }
        chat.setDescription(description);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    /** #82: аватарка чата (JPEG/PNG/WebP, до 10 МБ); старый файл удаляется после коммита best-effort. */
    @Transactional
    public ChatView setChatAvatar(UUID currentUserId, UUID chatId, String contentType, long sizeBytes, java.io.InputStream input) {
        Chat chat = requireModeratableGroupOrChannel(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        if (sizeBytes > UserService.MAX_AVATAR_BYTES) {
            throw ApiException.payloadTooLarge("avatar exceeds max upload size of 10MB");
        }
        String normalizedType = contentType == null ? "" : contentType.toLowerCase(java.util.Locale.ROOT).trim();
        String extension = UserService.AVATAR_TYPES.get(normalizedType);
        if (extension == null) {
            throw ApiException.validation("avatar must be JPEG, PNG, GIF or WebP");
        }
        String oldKey = chat.getAvatarStorageKey();
        String newKey = "chat-avatars/" + UUID.randomUUID() + "." + extension;
        fileStorage.put(newKey, input, sizeBytes);
        chat.setAvatarStorageKey(newKey);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, currentUserId);
        if (oldKey != null && !oldKey.equals(newKey)) {
            deleteFileAfterCommit(oldKey);
        }
        return getChatView(currentUserId, chatId);
    }

    /** #82: удалить аватарку чата (если её нет — просто no-op). */
    @Transactional
    public ChatView deleteChatAvatar(UUID currentUserId, UUID chatId) {
        Chat chat = requireModeratableGroupOrChannel(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        String oldKey = chat.getAvatarStorageKey();
        if (oldKey == null) {
            return getChatView(currentUserId, chatId);
        }
        chat.setAvatarStorageKey(null);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, currentUserId);
        deleteFileAfterCommit(oldKey);
        return getChatView(currentUserId, chatId);
    }

    /** #85: уведомления чата (mutedUntil=null при muteChange снимает mute) и превью/звук/вибрация. */
    @Transactional
    public ChatView updateNotificationSettings(UUID currentUserId, UUID chatId, Instant mutedUntil,
                                               Boolean preview, Boolean sound, Boolean vibrate, boolean muteChange) {
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        if (muteChange && mutedUntil != null && !mutedUntil.isAfter(Instant.now())) {
            throw ApiException.validation("mutedUntil must be in the future");
        }
        me.updateNotificationSettings(mutedUntil, preview, sound, vibrate, muteChange);
        chatRepository.saveParticipant(me);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    /** #7: закрепить/открепить чат у пользователя (порядок списка — закреплённые сверху). */
    @Transactional
    public ChatView setChatPinned(UUID currentUserId, UUID chatId, boolean pinned) {
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        // #254: лимит только на новое закрепление; повтор для уже закреплённого — не ошибка
        // (порядок не меняем), а снять можно всегда. Если закреплено больше лимита (было до
        // #254) — эти чаты остаются, новые ждут, пока не станет меньше.
        if (pinned && me.getPinnedAt() != null) return getChatView(currentUserId, chatId);
        if (pinned && chatRepository.countPinnedChats(currentUserId) >= MAX_PINNED_CHATS) {
            throw ApiException.pinLimit(MAX_PINNED_CHATS);
        }
        me.setPinnedAt(pinned ? Instant.now() : null);
        chatRepository.saveParticipant(me);
        publishChatUpdated(chatId, currentUserId);
        return getChatView(currentUserId, chatId);
    }

    /** #7: закрепить сообщение в шапке чата (одно на чат). */
    @Transactional
    public Message pinMessage(UUID currentUserId, UUID chatId, UUID messageId) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(chatId))
                .orElseThrow(() -> ApiException.notFound("message"));
        if (message.isDeleted()) throw ApiException.validation("cannot pin a deleted message");
        messageRepository.pinMessage(chatId, messageId, currentUserId, Instant.now());
        publishChatUpdated(chatId, currentUserId);
        return message;
    }

    /** #7: снять закрепление сообщения (если его уже нет — просто no-op). */
    @Transactional
    public void unpinMessage(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        messageRepository.unpinMessage(chatId);
        publishChatUpdated(chatId, currentUserId);
    }

    // ---- #748: модерация через Bot API ----

    /** Бот — участник группы/канала с админ-ролью (OWNER/ADMIN/POSTER); иначе 404 (не участник) / 403 (не админ). */
    private ChatParticipant requireBotAdmin(UUID botId, UUID chatId, Chat chat) {
        if (chat.isSecret()) throw ApiException.notFound("chat");
        if (!chat.isGroup() && !chat.isChannel()) throw ApiException.validation("only GROUP and CHANNEL chats are supported");
        ChatParticipant me = chatRepository.findParticipant(chatId, botId).orElseThrow(() -> ApiException.notFound("chat"));
        if (!BotUpdateRouting.isAdminRole(me.getRole())) throw ApiException.forbidden("not enough rights");
        return me;
    }

    /** Как в Telegram: срок меньше 30 с или больше 366 суток от сейчас — навсегда (null). */
    static Instant normalizeUntil(Instant until, Instant now) {
        if (until == null) return null;
        if (until.isBefore(now.plusSeconds(30)) || until.isAfter(now.plus(java.time.Duration.ofDays(366)))) return null;
        return until;
    }

    /** #748: banChatMember — удалить участника и запретить вход до untilDate (null — навсегда). */
    @Transactional
    public void banByBot(UUID botId, UUID chatId, UUID userId, Instant untilDate) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireBotAdmin(botId, chatId, chat);
        userRepository.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        if (userId.equals(botId)) throw ApiException.validation("can't ban itself");
        ChatParticipant target = chatRepository.findParticipant(chatId, userId).orElse(null);
        if (userId.equals(chat.getCreatedBy()) || (target != null && target.isOwner())) {
            throw ApiException.validation("can't remove chat owner");
        }
        if (target != null && BotUpdateRouting.isAdminRole(target.getRole()) && !me.isOwner()) {
            throw ApiException.forbidden("not enough rights");
        }
        Instant now = Instant.now();
        banRepository.save(new ru.spiritus.domain.ChatBan(chatId, userId, botId, normalizeUntil(untilDate, now), now));
        if (target != null) chatRepository.deleteParticipant(chatId, userId);
        chat.touch(now);
        chatRepository.saveChat(chat);
        publishMyChatMemberRemoved(chatId, userId, botId, target == null ? null : target.getRole(), BotUpdateRouting.KICKED);
        publishChatUpdated(chatId, botId);
    }

    /**
     * #752: restrictChatMember — права участника без исключения из чата. Полный набор прав снимает ограничение.
     * Владельца ограничить нельзя; админа — только владельцу-боту (как {@link #banByBot}). until: {@link #normalizeUntil}.
     * Боты-админы получают chat_member member-&gt;restricted / restricted-&gt;member.
     */
    @Transactional
    public void restrictByBot(UUID botId, UUID chatId, UUID userId, boolean canSendMessages, boolean canSendMedia,
                              boolean canSendPolls, boolean canSendOther, Instant untilDate) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireBotAdmin(botId, chatId, chat);
        if (userId.equals(botId)) throw ApiException.validation("can't restrict itself");
        ChatParticipant target = chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.validation("user is not a member of this chat"));
        if (userId.equals(chat.getCreatedBy()) || target.isOwner()) {
            throw ApiException.validation("can't restrict chat owner");
        }
        if (BotUpdateRouting.isAdminRole(target.getRole()) && !me.isOwner()) {
            throw ApiException.forbidden("not enough rights");
        }
        Instant now = Instant.now();
        var repo = restrictionRepository;
        var previous = repo.find(chatId, userId).filter(r -> r.isActive(now)).orElse(null);
        var next = new ru.spiritus.domain.ChatRestriction(chatId, userId, canSendMessages, canSendMedia, canSendPolls,
                canSendOther, botId, normalizeUntil(untilDate, now), now);
        boolean restricted = !next.isFull();
        if (restricted) repo.save(next); else repo.delete(chatId, userId);
        if (previous == null && !restricted) return; // снимать нечего — без событий
        String roleStatus = BotUpdateRouting.status(target.getRole());
        publishMyChatMember(chatId, userId, botId, previous != null ? BotUpdateRouting.RESTRICTED : roleStatus,
                restricted ? BotUpdateRouting.RESTRICTED : roleStatus, null,
                restricted ? new ru.spiritus.application.port.out.BotUpdatePublisher.Permissions(canSendMessages, canSendMedia,
                        canSendPolls, canSendOther, next.untilDate()) : null);
        chat.touch(now);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, botId);
    }

    /** #748: unbanChatMember — снять бан; без onlyIfBanned участника, который в чате, удаляет (как в Telegram). */
    @Transactional
    public void unbanByBot(UUID botId, UUID chatId, UUID userId, boolean onlyIfBanned) {
        Chat chat = requireChat(chatId);
        requireBotAdmin(botId, chatId, chat);
        userRepository.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        if (banRepository.find(chatId, userId).isPresent()) {
            banRepository.delete(chatId, userId);
            publishMyChatMember(chatId, userId, botId, BotUpdateRouting.KICKED, BotUpdateRouting.LEFT);
            return;
        }
        if (onlyIfBanned) return;
        ChatParticipant target = chatRepository.findParticipant(chatId, userId).orElse(null);
        if (target == null || userId.equals(botId)) return;
        if (userId.equals(chat.getCreatedBy()) || target.isOwner()) throw ApiException.validation("can't remove chat owner");
        chatRepository.deleteParticipant(chatId, userId);
        chat.touch(Instant.now());
        chatRepository.saveChat(chat);
        publishMyChatMemberRemoved(chatId, userId, botId, target.getRole(), BotUpdateRouting.LEFT);
        publishChatUpdated(chatId, botId);
    }

    private void requireBotCanPin(UUID botId, UUID chatId, Chat chat) {
        if (chat.isSecret()) throw ApiException.notFound("chat");
        ChatParticipant me = chatRepository.findParticipant(chatId, botId).orElseThrow(() -> ApiException.notFound("chat"));
        if ((chat.isGroup() || chat.isChannel()) && !BotUpdateRouting.isAdminRole(me.getRole())) {
            throw ApiException.forbidden("not enough rights");
        }
    }

    /** #748: pinChatMessage; chatSeq — message_id Bot API. */
    @Transactional
    public void pinByBot(UUID botId, UUID chatId, long chatSeq) {
        Chat chat = requireChat(chatId);
        requireBotCanPin(botId, chatId, chat);
        Message message = messageRepository.findByChatSeq(chatId, chatSeq).orElseThrow(() -> ApiException.notFound("message"));
        pinMessage(botId, chatId, message.getId());
    }

    /** #748: unpinChatMessage / unpinAllChatMessages: chatSeq == null — снять текущее; иначе только если совпадает. */
    @Transactional
    public void unpinByBot(UUID botId, UUID chatId, Long chatSeq) {
        Chat chat = requireChat(chatId);
        requireBotCanPin(botId, chatId, chat);
        Message pinned = messageRepository.findPinnedMessage(chatId).orElse(null);
        if (pinned == null) return;
        if (chatSeq != null && !chatSeq.equals(pinned.getChatSeq())) return;
        unpinMessage(botId, chatId);
    }

    /** #7 «Очистить историю»: мягко удалить все сообщения чата и его уведомления. */
    @Transactional
    public void clearHistory(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        requireCanModerate(chat, me);
        Instant now = Instant.now();
        messageRepository.softDeleteAllInChat(chatId, now);
        messageRepository.deleteNotificationsByChatId(chatId);
        messageRepository.unpinMessage(chatId);
        chat.touch(now);
        chatRepository.saveChat(chat);
        publishChatUpdated(chatId, currentUserId);
    }

    /** #72: выйти из группы/канала; владелец должен сначала передать владение или удалить чат. */
    @Transactional
    public void leaveChat(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        if (!chat.isGroup() && !chat.isChannel()) {
            throw ApiException.validation("leaving is supported only for GROUP and CHANNEL chats");
        }
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        if (me.isOwner() && countOwners(chatId) <= 1) {
            throw ApiException.validation("owner must transfer ownership or delete the chat");
        }
        chatRepository.deleteParticipant(chatId, currentUserId);
        chat.touch(Instant.now());
        chatRepository.saveChat(chat);
        publishMyChatMemberRemoved(chatId, currentUserId, currentUserId, me.getRole(), BotUpdateRouting.LEFT);
        publishChatUpdated(chatId, currentUserId, List.of(currentUserId));
    }

    /** #72: удалить группу/канал (только OWNER) вместе с сообщениями, файлами и уведомлениями. */
    @Transactional
    public void deleteChat(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        if (!chat.isGroup() && !chat.isChannel()) {
            throw ApiException.validation("deleting is supported only for GROUP and CHANNEL chats");
        }
        ChatParticipant me = requireParticipant(chatId, currentUserId);
        if (!me.isOwner()) {
            throw ApiException.forbidden("only the chat owner can delete the chat");
        }
        List<UUID> memberIds = chatRepository.findParticipants(chatId).stream().map(ChatParticipant::getUserId).toList();
        // #313: файлы удаляются после коммита — дисковый I/O не держит транзакцию, откат не оставит строк без файлов
        List<String> files = new java.util.ArrayList<>();
        List<Message> page;
        do {
            page = messageRepository.findAllInChat(chatId, 200);
            for (Message message : page) {
                for (ru.spiritus.domain.Attachment attachment : attachmentRepository.findByMessageId(message.getId())) {
                    files.add(attachment.getStorageKey());
                    if (attachment.getProcessedStorageKey() != null) files.add(attachment.getProcessedStorageKey());
                    attachmentRepository.delete(attachment);
                }
                messageRepository.deleteNotificationsByMessageId(message.getId());
                messageRepository.delete(message);
            }
        } while (!page.isEmpty());
        messageRepository.deleteNotificationsByChatId(chatId);
        messageRepository.unpinMessage(chatId);
        for (UUID memberId : memberIds) {
            chatRepository.deleteParticipant(chatId, memberId);
        }
        chatInviteRepository.deleteByChatId(chatId);
        if (banRepository != null) banRepository.deleteByChatId(chatId);
        chatRepository.deleteChat(chatId);
        if (!files.isEmpty()) {
            Runnable removeFiles = () -> files.forEach(this::deleteFileQuietly);
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override public void afterCommit() { removeFiles.run(); }
                        });
            } else removeFiles.run();
        }
        // Удалённого чата в списке больше нет: событие заставит клиентов перечитать список.
        // #605: участников в БД уже нет — получателей передаём явно.
        publishChatUpdated(chatId, currentUserId, memberIds);
    }

    private void deleteFileQuietly(String storageKey) {
        try {
            fileStorage.delete(storageKey);
        } catch (RuntimeException e) {
            log.warn("failed to delete file {}: {}", storageKey, e.getMessage());
        }
    }

    /** Удаление файла после коммита транзакции (по образцу UserService): при откате ключ в БД останется старым. */
    private void deleteFileAfterCommit(String storageKey) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { deleteFileQuietly(storageKey); }
            });
        } else {
            deleteFileQuietly(storageKey);
        }
    }

    private long countOwners(UUID chatId) {
        return chatRepository.findParticipants(chatId).stream()
                .filter(ChatParticipant::isOwner)
                .count();
    }

    private ParticipantRole resolveAddRole(Chat chat, ParticipantRole requestedRole) {
        if (chat.isGroup()) {
            if (requestedRole == null) return ParticipantRole.MEMBER;
            if (requestedRole == ParticipantRole.MEMBER) return requestedRole;
            throw ApiException.validation("group members are invited as MEMBER");
        }
        // CHANNEL
        if (requestedRole == null) return ParticipantRole.SUBSCRIBER;
        if (requestedRole == ParticipantRole.ADMIN || requestedRole == ParticipantRole.SUBSCRIBER) {
            return requestedRole;
        }
        throw ApiException.validation("channel participants can be invited as ADMIN or SUBSCRIBER");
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
