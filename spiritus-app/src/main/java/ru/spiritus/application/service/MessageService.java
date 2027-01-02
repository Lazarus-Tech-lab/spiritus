package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageMentionRepository;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.PostCommentReadRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.MentionParser;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.SystemAccount;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** MessageService: отправка (текст/вложения/стикеры/SECRET), пересылка, поиск и фильтры, read-receipts, cleanup SECRET. */
@Service
public class MessageService {
    /** Максимальная длина текста одного сообщения (#156). Длинный текст клиент делит на части. */
    public static final int MAX_BODY_LENGTH = 4096;
    /** В SECRET-чате body — base64-шифротекст (до ~4/3 от UTF-8 байт ×4 на символ), поэтому лимит больше. */
    public static final int MAX_SECRET_BODY_LENGTH = 24_576;

    private static final Logger log = LoggerFactory.getLogger(MessageService.class);

    /** Страница сообщений с курсором (поиск и комментарии). */
    public record CursorPage(List<Message> items, String nextCursor) {}
    /** Read-поля сообщения по lastReadAt участников. */
    /** #253: комментарии канала (новейшие первыми) + посты, к которым они относятся. */
    public record ChannelComments(List<Message> items, List<Message> posts, String nextCursor, long unreadCount) {}
    /** #253: строка «Комментарии канала» в списке чатов администратора. */
    public record CommentThreadSummary(UUID chatId, String title, Message lastComment, long unreadCount) {}

    public record ReadStats(boolean readByMe, long readCount, boolean isReadByAll) {}
    public record ReaderInfo(UUID userId, Instant lastReadAt) {}
    public record ReadReceipts(UUID messageId, List<ReaderInfo> readBy, List<ReaderInfo> unreadBy) {}

    private final MessageRepository messageRepository;
    private final ChatRepository chatRepository;
    private final AttachmentService attachmentService;
    private final AttachmentRepository attachmentRepository;
    private final MessageEventPublisher messageEventPublisher;
    private final UserRepository userRepository;
    private final StickerPackService stickerPackService;
    private final FileStorage fileStorage;
    private final MessageMentionRepository mentionRepository;
    private final PostCommentReadRepository postCommentReadRepository;

    public MessageService(MessageRepository messageRepository, ChatRepository chatRepository,
                          AttachmentService attachmentService, AttachmentRepository attachmentRepository,
                          MessageEventPublisher messageEventPublisher,
                          UserRepository userRepository, StickerPackService stickerPackService,
                          FileStorage fileStorage, MessageMentionRepository mentionRepository,
                          PostCommentReadRepository postCommentReadRepository) {
        this.messageRepository = messageRepository;
        this.chatRepository = chatRepository;
        this.attachmentService = attachmentService;
        this.attachmentRepository = attachmentRepository;
        this.messageEventPublisher = messageEventPublisher;
        this.userRepository = userRepository;
        this.stickerPackService = stickerPackService;
        this.fileStorage = fileStorage;
        this.mentionRepository = mentionRepository;
        this.postCommentReadRepository = postCommentReadRepository;
    }

    /**
     * Блок-схема sendMessage: участник и право писать (канал: OWNER/ADMIN/POSTER) или комментировать?
     * Нет -> 403; да -> в TX сохранить (parent/стикер-снапшот/SECRET шифротекст+expiresAt), привязать вложения, обновить chat;
     * после коммита опубликовать message.created.
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce, null);
    }

    /** То же, с ответом на сообщение (#8): replyToMessageId — живое сообщение этого же чата и той же ветки комментариев. */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce,
                replyToMessageId, null);
    }

    /**
     * То же, с ключом идемпотентности (#31, B8): клиент генерирует clientNonce при постановке в очередь
     * исходящих; повтор после таймаута/обрыва сети возвращает уже созданное сообщение вместо дубля.
     * Проверка идемпотентности — после всех прав, перед созданием; ключ пишется в той же TX.
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId,
                               String clientNonce) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce,
                replyToMessageId, clientNonce, null, null);
    }

    /** #160: максимум символов в quoteText. */
    public static final int MAX_QUOTE_LENGTH = 1024;

    /**
     * То же, с цитатой фрагмента (#160): quoteText требует replyToMessageId, не допускается в SECRET
     * (иначе утечёт открытым текстом), после trim не пуст и ≤ 1024; quoteOffset ≥ 0, без quoteText игнорируется.
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId,
                               String clientNonce, String quoteText, Integer quoteOffset) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce, replyToMessageId,
                clientNonce, quoteText, quoteOffset, null);
    }

    private ChatTopicService chatTopics;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setChatTopics(ChatTopicService chatTopics) { this.chatTopics = chatTopics; }

    private ChatRestrictionPolicy restrictions;

    /** #752: ограничения участника (опционально — в юнит-тестах без контекста проверки нет). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestrictions(ChatRestrictionPolicy restrictions) { this.restrictions = restrictions; }

    private void requireAllowed(Chat chat, UUID userId, ru.spiritus.domain.ChatRestriction.Kind kind) {
        var policy = restrictions;
        if (policy != null) policy.require(chat, userId, kind);
    }

    /**
     * То же, с темой форума (#424): topicId — тема группы-форума; null в форуме — «General».
     * Вне форума topicId недопустим (400); чужая тема — 400; закрытая — только автору темы и OWNER/ADMIN (403).
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId,
                               String clientNonce, String quoteText, Integer quoteOffset, UUID topicId) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce, replyToMessageId,
                clientNonce, quoteText, quoteOffset, topicId, null);
    }

    /**
     * То же, с сообщением-контактом (#586): contactUserId — чей профиль отправить. Запрещено в SECRET (403),
     * совместно с вложениями/стикером/цитатой/комментарием — 400, неизвестный пользователь — 404.
     * body перезаписывается на «@username» (запасной текст для клиентов без поддержки контактов).
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId,
                               String clientNonce, String quoteText, Integer quoteOffset, UUID topicId,
                               UUID contactUserId) {
        return sendMessage(senderId, chatId, body, attachmentIds, parentMessageId, stickerId, nonce, replyToMessageId,
                clientNonce, quoteText, quoteOffset, topicId, contactUserId, null);
    }

    /** #696: предел разметки кнопок под сообщением (JSON, байт UTF-8). */
    public static final int MAX_REPLY_MARKUP_BYTES = 8 * 1024;

    /**
     * То же, с разметкой кнопок (#696): replyMarkup — JSON, как есть (отправка ботом через Bot API);
     * пусто — без кнопок, больше {@link #MAX_REPLY_MARKUP_BYTES} — 400.
     */
    @Transactional
    public Message sendMessage(UUID senderId, UUID chatId, String body, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, String nonce, UUID replyToMessageId,
                               String clientNonce, String quoteText, Integer quoteOffset, UUID topicId,
                               UUID contactUserId, String replyMarkup) {
        requireMarkupSize(replyMarkup);
        Chat chat = requireChat(chatId);
        ChatParticipant participant = requireParticipant(chatId, senderId);
        requireWriteRight(chat, participant, parentMessageId != null);
        boolean filesForPolicy = attachmentIds != null && attachmentIds.stream().anyMatch(Objects::nonNull);
        requireAllowed(chat, senderId, contactUserId != null || filesForPolicy ? ru.spiritus.domain.ChatRestriction.Kind.MEDIA
                : stickerId != null ? ru.spiritus.domain.ChatRestriction.Kind.OTHER : ru.spiritus.domain.ChatRestriction.Kind.MESSAGE);
        if (contactUserId != null) {
            return sendContact(senderId, chat, participant, attachmentIds, parentMessageId, stickerId,
                    replyToMessageId, clientNonce, quoteText, topicId, contactUserId);
        }
        validateParent(chat, parentMessageId);
        validateReplyTo(chat, parentMessageId, replyToMessageId);

        boolean secret = chat.isSecret();
        String quote = quoteText == null ? null : quoteText.trim();
        if (quote != null) {
            if (secret) throw ApiException.validation("quoteText is not allowed in secret chats");
            if (replyToMessageId == null) throw ApiException.validation("quoteText requires replyToMessageId");
            if (quote.isEmpty()) throw ApiException.validation("quoteText must not be blank");
            if (quote.length() > MAX_QUOTE_LENGTH) {
                throw ApiException.validation("quoteText is too long (max " + MAX_QUOTE_LENGTH + ")");
            }
            if (quoteOffset != null && quoteOffset < 0) throw ApiException.validation("quoteOffset must be >= 0");
        }
        Integer quoteOff = quote == null ? null : quoteOffset;
        if (secret && stickerId != null) {
            throw ApiException.forbidden("stickers are not allowed in secret chats");
        }
        if (secret && (nonce == null || nonce.isBlank())) {
            throw ApiException.validation("nonce is required for secret messages");
        }
        boolean hasAttachments = attachmentIds != null && attachmentIds.stream().anyMatch(Objects::nonNull);
        if (stickerId != null && hasAttachments) {
            throw ApiException.validation("send either attachmentIds or stickerId, not both");
        }
        String normalizedBody = body == null ? null : body.trim();
        requireBodyLength(normalizedBody, secret);
        boolean hasContent = hasAttachments || stickerId != null;
        if ((normalizedBody == null || normalizedBody.isEmpty()) && !hasContent) {
            throw ApiException.validation("body must not be blank without attachments");
        }

        String idempotencyKey = clientNonce == null || clientNonce.isBlank() ? null : clientNonce.trim();
        if (idempotencyKey != null) {
            java.util.Optional<Message> alreadySent = messageRepository.findByClientNonce(senderId, chatId, idempotencyKey);
            if (alreadySent.isPresent()) {
                // Повтор из очереди: сообщение уже создано (вложения привязаны в той же TX) — дубль не нужен.
                return alreadySent.get();
            }
        }

        StickerPackService.StickerSnapshot stickerSnapshot = stickerId == null ? null
                : stickerPackService.resolveStickerForSending(senderId, stickerId);

        Message message = secret
                ? Message.createSecret(chatId, senderId, body, nonce.trim(), replyToMessageId)
                : Message.create(chatId, senderId, body, parentMessageId, replyToMessageId, quote, quoteOff);
        if (replyMarkup != null && !replyMarkup.isBlank()) message.withReplyMarkup(replyMarkup);
        if (chatTopics != null && parentMessageId == null) {
            chatTopics.routeMessage(chat, participant, topicId, message);
        } else if (topicId != null) {
            throw ApiException.validation(parentMessageId != null
                    ? "topicId is not allowed for comments" : "chat is not a forum");
        }
        message = messageRepository.save(message);
        if (idempotencyKey != null) {
            messageRepository.saveClientNonce(senderId, chatId, idempotencyKey, message.getId());
        }
        if (stickerSnapshot != null) {
            attachmentRepository.save(Attachment.createStickerSnapshot(senderId, message.getId(),
                    stickerSnapshot.stickerId(), stickerSnapshot.packId(), stickerSnapshot.contentType(),
                    stickerSnapshot.sizeBytes(), stickerSnapshot.storageKey()));
        }
        attachmentService.claimForMessage(senderId, message.getId(), attachmentIds);
        // #25/#27: упоминания только в групповых чатах и каналах; в SECRET сервер видит шифротекст — пропускаем.
        if (!secret) {
            syncMentions(message.getId(), chat, senderId, message.getBody());
        }
        chatRepository.touchChatIfStale(chatId, message.getCreatedAt()); // #575
        if (!secret) {
            scheduleLinkPreview(chatId, message.getId(), senderId, message.getBody());
        }
        messageEventPublisher.publishMessageCreated(message);
        // #48: другим устройствам автора — message.created по chat-events (получатели узнают через уведомления).
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, chatId, senderId, message.getId(), message.getCreatedAt()));
        notifyIfWroteToSystem(chat, senderId, message.getId());
        publishToBotAfterCommit(chat, message, senderId);
        return message;
    }

    /**
     * #700: отправка выбранного inline-результата бота человеком («via @bot»). Права и проверки те же, что у
     * {@link #sendMessage}: участник, право писать (канал), ответ, тема форума; SECRET запрещён (403).
     * body — текст статьи или подпись (может быть пустым при файле/стикере); вложения бота копируются
     * ({@code Attachment.copyForMessage}), стикер берётся снапшотом; replyMarkup — JSON кнопок под сообщением.
     */
    @Transactional
    public Message sendInlineResult(UUID senderId, UUID chatId, UUID viaBotId, String body, String replyMarkup,
                                    Collection<Attachment> botAttachments, UUID stickerId,
                                    UUID topicId, UUID replyToMessageId) {
        Chat chat = requireChat(chatId);
        ChatParticipant participant = requireParticipant(chatId, senderId);
        if (chat.isSecret()) {
            throw ApiException.forbidden("inline results are not allowed in secret chats");
        }
        requireWriteRight(chat, participant, false);
        requireAllowed(chat, senderId, ru.spiritus.domain.ChatRestriction.Kind.OTHER);
        validateReplyTo(chat, null, replyToMessageId);
        String normalizedBody = body == null ? null : body.trim();
        requireBodyLength(normalizedBody, false);
        boolean hasFiles = (botAttachments != null && !botAttachments.isEmpty()) || stickerId != null;
        if ((normalizedBody == null || normalizedBody.isEmpty()) && !hasFiles) {
            throw ApiException.validation("inline result has no content");
        }
        StickerPackService.StickerSnapshot stickerSnapshot = stickerId == null ? null
                : stickerPackService.resolveStickerForInline(viaBotId, stickerId); // доступность — боту, не отправителю

        Message message = Message.create(chatId, senderId, normalizedBody, null, replyToMessageId)
                .withViaBotId(viaBotId).withReplyMarkup(replyMarkup);
        if (chatTopics != null) {
            chatTopics.routeMessage(chat, participant, topicId, message);
        } else if (topicId != null) {
            throw ApiException.validation("chat is not a forum");
        }
        message = messageRepository.save(message);
        if (stickerSnapshot != null) {
            attachmentRepository.save(Attachment.createStickerSnapshot(senderId, message.getId(),
                    stickerSnapshot.stickerId(), stickerSnapshot.packId(), stickerSnapshot.contentType(),
                    stickerSnapshot.sizeBytes(), stickerSnapshot.storageKey()));
        }
        if (botAttachments != null) {
            for (Attachment original : botAttachments) {
                attachmentRepository.save(original.copyForMessage(message.getId()));
            }
        }
        syncMentions(message.getId(), chat, senderId, message.getBody());
        chatRepository.touchChatIfStale(chatId, message.getCreatedAt()); // #575
        scheduleLinkPreview(chatId, message.getId(), senderId, message.getBody());
        messageEventPublisher.publishMessageCreated(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, chatId, senderId, message.getId(), message.getCreatedAt()));
        return message;
    }

    private org.springframework.context.ApplicationEventPublisher appEvents;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAppEvents(org.springframework.context.ApplicationEventPublisher appEvents) { this.appEvents = appEvents; }

    /** #691/#694: личный чат → id системного собеседника (или NONE). Состав DIRECT не меняется — кэшируем, с потолком. */
    private final java.util.Map<UUID, UUID> systemChatCache = new java.util.concurrent.ConcurrentHashMap<>();
    private static final UUID NONE = new UUID(0L, 0L);
    private static final UUID[] SYSTEM_IDS = {SystemAccount.ID, ru.spiritus.domain.BotFather.ID};
    private static final int SYSTEM_CHAT_CACHE_MAX = 50_000;

    private UUID systemPeer(Chat chat, UUID senderId) {
        for (UUID sid : SYSTEM_IDS) if (sid.equals(chat.getCreatedBy())) return sid;
        UUID found = systemChatCache.computeIfAbsent(chat.getId(), id -> {
            for (UUID sid : SYSTEM_IDS) {
                if (chatRepository.findDirectChatIdByPair(senderId, sid).filter(id::equals).isPresent()) return sid;
            }
            return NONE;
        });
        if (systemChatCache.size() > SYSTEM_CHAT_CACHE_MAX) systemChatCache.clear();
        return found;
    }

    /** #691/#694: сообщение в личный чат с системным аккаунтом → событие (справка/диалог после коммита). */
    private void notifyIfWroteToSystem(Chat chat, UUID senderId, UUID messageId) {
        if (appEvents == null || !chat.isDirect()) return;
        for (UUID sid : SYSTEM_IDS) if (sid.equals(senderId)) return;
        UUID system = systemPeer(chat, senderId);
        if (!NONE.equals(system)) {
            appEvents.publishEvent(new ru.spiritus.application.event.UserWroteToSystem(senderId, chat.getId(), system, messageId));
        }
    }

    private ru.spiritus.application.port.out.BotRepository botRepository;
    private ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBotUpdates(ru.spiritus.application.port.out.BotRepository botRepository,
                       ru.spiritus.application.port.out.BotUpdatePublisher botUpdatePublisher) {
        this.botRepository = botRepository;
        this.botUpdatePublisher = botUpdatePublisher;
    }

    /** #695: личный чат → id собеседника отправителя (или NONE). Состав DIRECT не меняется — кешируем, с потолком. */
    private final java.util.Map<UUID, UUID> directPeerCache = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int DIRECT_PEER_CACHE_MAX = 50_000;

    /** #698: боты-участники группы/канала (privacy, ник, админство) — кеш на чат с TTL; сбрасывается при смене состава/ролей. */
    private record BotMember(UUID userId, String username, boolean privacyMode, boolean admin) {}
    private record BotMembers(java.util.List<BotMember> bots, long loadedAtMillis) {}
    private final java.util.Map<UUID, BotMembers> chatBotsCache = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CHAT_BOTS_TTL_MS = 60_000L;

    /** #698: состав ботов чата изменился (добавили/удалили/сменили роль или настройки) — забыть кеш. */
    public void invalidateChatBots(UUID chatId) { chatBotsCache.remove(chatId); }

    private java.util.List<BotMember> botMembers(UUID chatId) {
        long now = System.currentTimeMillis();
        BotMembers cached = chatBotsCache.get(chatId);
        if (cached != null && now - cached.loadedAtMillis() < CHAT_BOTS_TTL_MS) return cached.bots();
        java.util.List<BotMember> list = new java.util.ArrayList<>();
        for (ChatParticipant p : chatRepository.findParticipants(chatId)) {
            UUID uid = p.getUserId();
            if (!botRepository.isBot(uid)) continue;
            boolean system = false;
            for (UUID sid : SYSTEM_IDS) if (sid.equals(uid)) system = true;
            if (system) continue;
            var bot = botRepository.findByUserId(uid);
            var user = userRepository.findById(uid);
            if (bot.isEmpty() || user.isEmpty()) continue;
            list.add(new BotMember(uid, user.get().getUsername(), bot.get().isPrivacyMode(),
                    BotUpdateRouting.isAdminRole(p.getRole())));
        }
        if (chatBotsCache.size() > DIRECT_PEER_CACHE_MAX) chatBotsCache.clear();
        chatBotsCache.put(chatId, new BotMembers(java.util.List.copyOf(list), now));
        return list;
    }

    /** #698: сообщение человека в группе/канале → каждому боту-участнику по правилам privacy mode (канал — все). */
    private void publishToChatBots(Chat chat, Message message, UUID senderId, Instant editedAt) {
        var publisher = botUpdatePublisher;
        UUID chatId = chat.getId();
        Long seq = message.getChatSeq();
        if (seq == null) return;
        java.util.List<BotMember> members = botMembers(chatId);
        if (members.isEmpty()) return;
        Long replySeq = null;
        UUID replySender = null;
        if (message.getReplyToMessageId() != null) {
            var reply = messageRepository.findById(message.getReplyToMessageId());
            replySeq = reply.map(Message::getChatSeq).orElse(null);
            replySender = reply.map(Message::getSenderId).orElse(null);
        }
        boolean channel = chat.isChannel();
        var files = attachmentRepository.findByMessageId(message.getId()).stream()
                .map(a -> new ru.spiritus.application.port.out.BotUpdatePublisher.FileInfo(a.getId(), a.getKind().name(),
                        a.getFileName(), a.getContentType(), a.getSizeBytes(), a.getDurationSec()))
                .toList();
        Long threadNum = chatTopics == null ? null : chatTopics.threadNumOf(message);
        java.util.List<ru.spiritus.application.port.out.BotUpdatePublisher.MessageUpdate> updates = new java.util.ArrayList<>();
        for (BotMember b : members) {
            if (b.userId().equals(senderId)) continue;
            if (!channel && !BotUpdateRouting.deliverGroupMessage(b.privacyMode(), b.admin(), message.getBody(),
                    b.username(), b.userId().equals(replySender))) continue;
            updates.add(new ru.spiritus.application.port.out.BotUpdatePublisher.MessageUpdate(message.getId(), chatId, seq,
                    b.userId(), senderId, message.getBody(), message.getReplyMarkup(), replySeq, message.getCreatedAt(),
                    files, channel ? "CHANNEL" : "GROUP", replySender, threadNum, editedAt));
        }
        if (updates.isEmpty()) return;
        runAfterCommit(() -> {
            for (var update : updates) {
                try {
                    if (editedAt != null) {
                        if (channel) publisher.publishEditedChannelPost(update); else publisher.publishEditedMessage(update);
                    } else if (channel) publisher.publishChannelPost(update); else publisher.publishMessage(update);
                } catch (RuntimeException e) {
                    log.warn("failed to publish bot update for chat {}: {}", chatId, e.getMessage());
                }
            }
        });
    }

    private static void runAfterCommit(Runnable task) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { task.run(); }
                    });
        } else {
            task.run();
        }
    }

    /**
     * #695: новое сообщение человека в DIRECT с ботом → bot.update.message после коммита. Проверка «собеседник — бот»
     * не ходит в БД на каждое сообщение: собеседник чата кешируется (один запрос на чат), id ботов — в памяти
     * ({@code BotRepository.isBot}). Системные аккаунты (@spiritus, @botfather) обслуживает app, им не публикуем.
     * Сбой брокера только в лог — отправка сообщения не падает.
     */
    private void publishToBotAfterCommit(Chat chat, Message message, UUID senderId) {
        publishToBotAfterCommit(chat, message, senderId, null);
    }

    /** #748: editedAt != null — правка человеком (edited_message / edited_channel_post), иначе новое сообщение. */
    private void publishToBotAfterCommit(Chat chat, Message message, UUID senderId, Instant editedAt) {
        ru.spiritus.application.port.out.BotRepository bots = botRepository;
        ru.spiritus.application.port.out.BotUpdatePublisher publisher = botUpdatePublisher;
        if (bots == null || publisher == null) return;
        if (bots.isBot(senderId)) return;
        if (chat.isGroup() || chat.isChannel()) {
            publishToChatBots(chat, message, senderId, editedAt);
            return;
        }
        if (!chat.isDirect()) return;
        UUID chatId = chat.getId();
        UUID peer = directPeerCache.computeIfAbsent(chatId, id -> chatRepository.findParticipants(id).stream()
                .map(ChatParticipant::getUserId).filter(u -> !u.equals(senderId)).findFirst().orElse(NONE));
        if (directPeerCache.size() > DIRECT_PEER_CACHE_MAX) directPeerCache.clear();
        if (NONE.equals(peer) || !bots.isBot(peer)) return;
        for (UUID sid : SYSTEM_IDS) if (sid.equals(peer)) return;
        Long seq = message.getChatSeq();
        if (seq == null) return;
        Long replySeq = null;
        if (message.getReplyToMessageId() != null) {
            replySeq = messageRepository.findById(message.getReplyToMessageId()).map(Message::getChatSeq).orElse(null);
        }
        var files = attachmentRepository.findByMessageId(message.getId()).stream()
                .map(a -> new ru.spiritus.application.port.out.BotUpdatePublisher.FileInfo(a.getId(), a.getKind().name(),
                        a.getFileName(), a.getContentType(), a.getSizeBytes(), a.getDurationSec()))
                .toList();
        var update = new ru.spiritus.application.port.out.BotUpdatePublisher.MessageUpdate(message.getId(), chatId, seq,
                peer, senderId, message.getBody(), message.getReplyMarkup(), replySeq, message.getCreatedAt(), files)
                .withEditedAt(editedAt);
        Runnable task = () -> {
            try {
                if (editedAt != null) publisher.publishEditedMessage(update); else publisher.publishMessage(update);
            } catch (RuntimeException e) {
                log.warn("failed to publish bot.update.{} for chat {}: {}", editedAt != null ? "edited_message" : "message",
                        chatId, e.getMessage());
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
    }

    /**
     * #691: сообщение от системного аккаунта @spiritus (с inline-разметкой). Без проверок права писать;
     * публикуется как обычное сообщение (уведомление получателю, message.created другим устройствам).
     */
    @Transactional
    public Message sendSystemMessage(UUID chatId, String body, String replyMarkup) {
        return sendSystemMessage(SystemAccount.ID, chatId, body, replyMarkup);
    }

    /** #694: то же от любого SYSTEM-аккаунта (@botfather). */
    @Transactional
    public Message sendSystemMessage(UUID systemUserId, UUID chatId, String body, String replyMarkup) {
        requireChat(chatId);
        Message message = Message.create(chatId, systemUserId, body);
        if (replyMarkup != null) message.withReplyMarkup(replyMarkup);
        message = messageRepository.save(message);
        chatRepository.touchChatIfStale(chatId, message.getCreatedAt());
        messageEventPublisher.publishMessageCreated(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, chatId, systemUserId, message.getId(), message.getCreatedAt()));
        return message;
    }

    /** #691: правка своего сообщения системным аккаунтом: новый текст и разметка (null — кнопки сняты), message.updated. */
    @Transactional
    public Message editSystemMessage(UUID chatId, UUID messageId, String newBody, String replyMarkup) {
        return editSystemMessage(SystemAccount.ID, chatId, messageId, newBody, replyMarkup);
    }

    /** #694: правка сообщения указанного SYSTEM-аккаунта. */
    @Transactional
    public Message editSystemMessage(UUID systemUserId, UUID chatId, UUID messageId, String newBody, String replyMarkup) {
        Message message = requireMessageInChat(chatId, messageId);
        if (!systemUserId.equals(message.getSenderId())) throw ApiException.forbidden("not a system message");
        message.edit(newBody, Instant.now());
        message.withReplyMarkup(replyMarkup);
        Message saved = messageRepository.save(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_UPDATED, chatId, systemUserId, messageId, saved.getEditedAt()));
        return saved;
    }

    private Message sendContact(UUID senderId, Chat chat, ChatParticipant participant, Collection<UUID> attachmentIds,
                               UUID parentMessageId, UUID stickerId, UUID replyToMessageId, String clientNonce,
                               String quoteText, UUID topicId, UUID contactUserId) {
        UUID chatId = chat.getId();
        if (chat.isSecret()) {
            throw ApiException.forbidden("contacts are not allowed in secret chats");
        }
        boolean hasAttachments = attachmentIds != null && attachmentIds.stream().anyMatch(Objects::nonNull);
        if (hasAttachments || stickerId != null || (quoteText != null && !quoteText.isBlank())) {
            throw ApiException.validation("contactUserId cannot be combined with attachments, sticker or quote");
        }
        if (parentMessageId != null) {
            throw ApiException.validation("contactUserId is not allowed for comments");
        }
        validateReplyTo(chat, null, replyToMessageId);
        String idempotencyKey = clientNonce == null || clientNonce.isBlank() ? null : clientNonce.trim();
        if (idempotencyKey != null) {
            java.util.Optional<Message> alreadySent = messageRepository.findByClientNonce(senderId, chatId, idempotencyKey);
            if (alreadySent.isPresent()) return alreadySent.get();
        }
        var contact = userRepository.findById(contactUserId).orElseThrow(() -> ApiException.notFound("user"));
        Message message = Message.createContact(chatId, senderId, "@" + contact.getUsername(), contactUserId);
        if (chatTopics != null) {
            chatTopics.routeMessage(chat, participant, topicId, message);
        } else if (topicId != null) {
            throw ApiException.validation("chat is not a forum");
        }
        message = messageRepository.save(message);
        if (idempotencyKey != null) {
            messageRepository.saveClientNonce(senderId, chatId, idempotencyKey, message.getId());
        }
        chatRepository.touchChatIfStale(chatId, message.getCreatedAt()); // #575
        messageEventPublisher.publishMessageCreated(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, chatId, senderId, message.getId(), message.getCreatedAt()));
        return message;
    }

    private ru.spiritus.application.port.out.CallRepository calls;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setCalls(@org.springframework.context.annotation.Lazy ru.spiritus.application.port.out.CallRepository calls) { this.calls = calls; }

    /**
     * #465: служебный бабл итога звонка от инициатора (body — запасной текст для клиентов без поддержки звонков).
     * Без проверок права писать: звонок уже состоялся/не состоялся, а бабл — его след в чате. Публикуется как обычное
     * сообщение (notification.created получателю, message.created — другим устройствам автора).
     */
    @Transactional
    public Message createCallMessage(UUID callerId, UUID chatId, String body) {
        Chat chat = requireChat(chatId);
        Message message = messageRepository.save(Message.create(chatId, callerId, body));
        chatRepository.touchChatIfStale(chatId, message.getCreatedAt()); // #575
        messageEventPublisher.publishMessageCreated(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, chatId, callerId, message.getId(), message.getCreatedAt()));
        return message;
    }

    /** Отправка стикера отдельным входом (снапшот создаёт StickerPackService.resolveStickerForSending). */
    @Transactional
    public Message sendStickerMessage(UUID senderId, UUID chatId, UUID stickerId) {
        return sendMessage(senderId, chatId, null, null, null, stickerId, null);
    }

    /** Пересылка: участник обоих чатов; в канал — только с правом писать; из/в SECRET запрещено (403). */
    @Transactional
    public Message forwardMessage(UUID senderId, UUID targetChatId, UUID sourceMessageId) {
        return forwardMessage(senderId, targetChatId, sourceMessageId, null);
    }

    /** #750: то же, в тему форума (topicId; null — как раньше: General/обычный чат). */
    @Transactional
    public Message forwardMessage(UUID senderId, UUID targetChatId, UUID sourceMessageId, UUID topicId) {
        Message source = messageRepository.findById(sourceMessageId)
                .orElseThrow(() -> ApiException.notFound("message"));
        if (source.isDeleted()) {
            throw ApiException.validation("cannot forward a deleted message");
        }
        Chat sourceChat = requireChat(source.getChatId());
        Chat targetChat = requireChat(targetChatId);
        if (sourceChat.isSecret() || targetChat.isSecret()) {
            throw ApiException.forbidden("forwarding from/to secret chats is forbidden");
        }
        requireParticipant(source.getChatId(), senderId);
        ChatParticipant targetParticipant = requireParticipant(targetChatId, senderId);
        requireWriteRight(targetChat, targetParticipant, false);
        requireAllowed(targetChat, senderId, ru.spiritus.domain.ChatRestriction.Kind.MESSAGE);
        if (source.getContactUserId() != null || !attachmentRepository.findByMessageId(source.getId()).isEmpty()) {
            requireAllowed(targetChat, senderId, ru.spiritus.domain.ChatRestriction.Kind.MEDIA);
        }

        String nickname = userRepository.findById(source.getSenderId())
                .map(u -> u.getUsername()).orElse("unknown");
        Message copy = Message.createForward(targetChatId, senderId, source.getBody(),
                source.getId(), source.getSenderId(), nickname, source.getContactUserId());
        copy.withViaBotId(source.getViaBotId()); // #740: «via @bot» сохраняется при пересылке
        if (topicId != null) {
            if (chatTopics == null) throw ApiException.validation("chat is not a forum");
            chatTopics.routeMessage(targetChat, targetParticipant, topicId, copy);
        }
        copy = messageRepository.save(copy);
        for (Attachment original : attachmentRepository.findByMessageId(source.getId())) {
            attachmentRepository.save(original.copyForMessage(copy.getId()));
        }
        syncMentions(copy.getId(), targetChat, senderId, copy.getBody());
        if (chatTopics != null && topicId == null) chatTopics.touchGeneral(targetChat, copy.getCreatedAt());
        chatRepository.touchChatIfStale(targetChatId, copy.getCreatedAt()); // #575
        messageEventPublisher.publishMessageCreated(copy);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, targetChatId, senderId, copy.getId(), copy.getCreatedAt()));
        return copy;
    }

    /** Источник для пересылки/копирования ботом: живое сообщение чата, в котором бот участник (SECRET — 404). */
    private Message botSource(UUID botId, UUID fromChatId, UUID messageId, String what) {
        Chat from = requireChat(fromChatId);
        if (from.isSecret()) throw ApiException.notFound("chat");
        requireParticipant(fromChatId, botId);
        return messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(fromChatId) && !m.isDeleted())
                .orElseThrow(() -> ApiException.validation("message to " + what + " not found"));
    }

    /** #735: пересылка ботом (forwardMessage) — бот участник обоих чатов, SECRET недоступен (404), остальное как у людей. */
    @Transactional
    public Message forwardByBot(UUID botId, UUID targetChatId, UUID fromChatId, UUID messageId) {
        return forwardByBot(botId, targetChatId, fromChatId, messageId, null);
    }

    /** #750: то же, в тему форума. */
    @Transactional
    public Message forwardByBot(UUID botId, UUID targetChatId, UUID fromChatId, UUID messageId, UUID topicId) {
        if (requireChat(targetChatId).isSecret()) throw ApiException.notFound("chat");
        botSource(botId, fromChatId, messageId, "forward");
        return forwardMessage(botId, targetChatId, messageId, topicId);
    }

    /**
     * #735: копирование ботом (copyMessage): новое сообщение без шапки «переслано», вложения копируются.
     * replaceCaption — подставить {@code caption} вместо исходного текста; replyMarkup — кнопки нового сообщения.
     */
    @Transactional
    public Message copyByBot(UUID botId, UUID targetChatId, UUID fromChatId, UUID messageId, boolean replaceCaption,
                             String caption, String replyMarkup, UUID replyToMessageId) {
        return copyByBot(botId, targetChatId, fromChatId, messageId, replaceCaption, caption, replyMarkup,
                replyToMessageId, null);
    }

    /** #750: то же, в тему форума (topicId). */
    @Transactional
    public Message copyByBot(UUID botId, UUID targetChatId, UUID fromChatId, UUID messageId, boolean replaceCaption,
                             String caption, String replyMarkup, UUID replyToMessageId, UUID topicId) {
        requireMarkupSize(replyMarkup);
        Chat target = requireChat(targetChatId);
        if (target.isSecret()) throw ApiException.notFound("chat");
        Message source = botSource(botId, fromChatId, messageId, "copy");
        ChatParticipant participant = requireParticipant(targetChatId, botId);
        requireWriteRight(target, participant, false);
        requireAllowed(target, botId, ru.spiritus.domain.ChatRestriction.Kind.MESSAGE);
        validateReplyTo(target, null, replyToMessageId);
        List<Attachment> files = attachmentRepository.findByMessageId(source.getId());
        String body = replaceCaption ? caption : source.getBody();
        String normalized = body == null ? null : body.trim();
        requireBodyLength(normalized, false);
        if ((normalized == null || normalized.isEmpty()) && files.isEmpty()) {
            throw ApiException.validation("message can't be copied");
        }
        Message message = Message.create(targetChatId, botId, normalized, null, replyToMessageId);
        if (replyMarkup != null && !replyMarkup.isBlank()) message.withReplyMarkup(replyMarkup);
        if (chatTopics == null && topicId != null) throw ApiException.validation("chat is not a forum");
        if (chatTopics != null) chatTopics.routeMessage(target, participant, topicId, message);
        message = messageRepository.save(message);
        for (Attachment original : files) attachmentRepository.save(original.copyForMessage(message.getId()));
        syncMentions(message.getId(), target, botId, message.getBody());
        chatRepository.touchChatIfStale(targetChatId, message.getCreatedAt());
        scheduleLinkPreview(targetChatId, message.getId(), botId, message.getBody());
        messageEventPublisher.publishMessageCreated(message);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_CREATED, targetChatId, botId, message.getId(), message.getCreatedAt()));
        return message;
    }

    @Transactional(readOnly = true)
    public List<Message> getHistory(UUID currentUserId, UUID chatId, Instant before, Instant after, int limit,
                                    MessageRepository.Filter filter) {
        return getHistory(currentUserId, chatId, before, after, limit, filter, null);
    }

    /** #424: topicId — лента одной темы форума (General — сообщения без темы); null — вся лента, как раньше. */
    @Transactional(readOnly = true)
    public List<Message> getHistory(UUID currentUserId, UUID chatId, Instant before, Instant after, int limit,
                                    MessageRepository.Filter filter, UUID topicId) {
        Chat chat = requireChat(chatId);
        requireParticipant(chatId, currentUserId);
        if (chat.isSecret() && filter == MessageRepository.Filter.LINKS) {
            throw ApiException.validation("LINKS filter is unavailable for secret chats");
        }
        int lim = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        var f = filter == null ? MessageRepository.Filter.NONE : filter;
        if (topicId == null || chatTopics == null) {
            if (topicId != null) throw ApiException.validation("chat is not a forum");
            return messageRepository.findHistory(chatId, before, after, lim, f);
        }
        var feed = chatTopics.resolveFeed(chat, topicId);
        return messageRepository.findHistory(chatId, before, after, lim, f, feed.scope(), feed.topicId());
    }

    /** Поиск подстроки без учёта регистра по body внутри чата. Для SECRET недоступен (400) — текст шифрован. */
    @Transactional(readOnly = true)
    public CursorPage searchMessages(UUID currentUserId, UUID chatId, String query, String cursor, int limit) {
        Chat chat = requireChat(chatId);
        requireParticipant(chatId, currentUserId);
        if (chat.isSecret()) {
            throw ApiException.validation("search is unavailable for secret chats");
        }
        if (query == null || query.isBlank()) {
            throw ApiException.validation("query must not be blank");
        }
        int lim = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        CursorPosition pos = decodeCursor(cursor);
        List<Message> rows = messageRepository.searchByBody(chatId, query.trim().toLowerCase(java.util.Locale.ROOT),
                pos.at(), pos.id(), lim + 1);
        return toPage(rows, lim);
    }

    @Transactional(readOnly = true)
    public CursorPage listComments(UUID currentUserId, UUID chatId, UUID postId, String cursor, int limit) {
        requireParticipant(chatId, currentUserId);
        requireMessageInChat(chatId, postId);
        int lim = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        CursorPosition pos = decodeCursor(cursor);
        List<Message> rows = messageRepository.findComments(chatId, postId, pos.at(), pos.id(), lim + 1);
        return toPage(rows, lim);
    }

    /**
     * #253: «Комментарии канала» — комментарии ко всем постам, новейшие первыми, вместе с самими постами
     * (клиент группирует по посту). Видно только администраторам канала (OWNER/ADMIN).
     */
    @Transactional(readOnly = true)
    public ChannelComments listChannelComments(UUID currentUserId, UUID chatId, String cursor, int limit) {
        requireCommentModerator(currentUserId, chatId);
        int lim = Math.max(1, Math.min(limit <= 0 ? 50 : limit, 100));
        CursorPosition pos = decodeCursor(cursor);
        CursorPage page = toPage(messageRepository.findChannelComments(chatId, pos.at(), pos.id(), lim + 1), lim);
        List<UUID> postIds = page.items().stream().map(Message::getParentMessageId).distinct().toList();
        List<Message> posts = postIds.isEmpty() ? List.of() : messageRepository.findAllById(postIds);
        long unread = messageRepository.countUnreadCommentsByChatIds(currentUserId, List.of(chatId))
                .getOrDefault(chatId, java.util.Map.of()).values().stream().mapToLong(Long::longValue).sum();
        return new ChannelComments(page.items(), posts, page.nextCursor(), unread);
    }

    /**
     * #253: сводка для строк «Комментарии канала» в списке чатов — по одной на каждый канал, которым управляет
     * пользователь и где комментарии включены или уже есть. Все данные — батч-запросами.
     */
    @Transactional(readOnly = true)
    public List<CommentThreadSummary> listCommentThreads(UUID currentUserId) {
        List<Chat> channels = chatRepository.findAdministeredChannels(currentUserId);
        if (channels.isEmpty()) return List.of();
        List<UUID> ids = channels.stream().map(Chat::getId).toList();
        java.util.Map<UUID, Message> last = messageRepository.findLastCommentsByChatIds(ids);
        java.util.Map<UUID, java.util.Map<UUID, Long>> unread = messageRepository.countUnreadCommentsByChatIds(currentUserId, ids);
        return channels.stream()
                .filter(c -> c.isAllowComments() || last.containsKey(c.getId()))
                .map(c -> new CommentThreadSummary(c.getId(), c.getTitle(), last.get(c.getId()),
                        unread.getOrDefault(c.getId(), java.util.Map.of()).values().stream().mapToLong(Long::longValue).sum()))
                .toList();
    }

    /** #253: отметить прочитанными комментарии под всеми постами канала (маркеры те же, что у #83). */
    @Transactional
    public void markChannelCommentsRead(UUID currentUserId, UUID chatId) {
        requireCommentModerator(currentUserId, chatId);
        Instant now = Instant.now();
        messageRepository.countUnreadCommentsByChatIds(currentUserId, List.of(chatId))
                .getOrDefault(chatId, java.util.Map.of()).keySet()
                .forEach(postId -> postCommentReadRepository.saveReadAt(currentUserId, postId, now));
    }

    private void requireCommentModerator(UUID userId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant participant = requireParticipant(chatId, userId);
        if (!chat.isChannel()) {
            throw ApiException.validation("channel comments are available only for channels");
        }
        if (!participant.getRole().canModerateComments()) {
            throw ApiException.forbidden("channel comments are visible only to channel administrators");
        }
    }

    @Transactional(readOnly = true)
    public long countComments(UUID postId) {
        return messageRepository.countComments(postId);
    }

    @Transactional(readOnly = true)
    public java.util.Map<UUID, Long> countCommentsByPostIds(java.util.Collection<UUID> postIds) {
        return messageRepository.countCommentsByPostIds(postIds);
    }

    /** #83: отметить тред комментариев под постом прочитанным; маркер (user, post) -> read_at живёт на сервере. */
    @Transactional
    public void markCommentsRead(UUID currentUserId, UUID chatId, UUID postId, Instant at) {
        requireParticipant(chatId, currentUserId);
        requireMessageInChat(chatId, postId);
        postCommentReadRepository.saveReadAt(currentUserId, postId, at == null ? Instant.now() : at);
    }

    /**
     * #83: батч числа непрочитанных комментариев по постам: посты без маркера — непрочитаны все
     * (кроме своих и удалённых), посты с маркером — только созданные после read_at. Только батч-запросы (без N+1).
     */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, Long> unreadCommentsByPostIds(UUID viewer, java.util.Collection<UUID> postIds) {
        if (viewer == null || postIds == null || postIds.isEmpty()) return java.util.Map.of();
        java.util.Map<UUID, Instant> readAt = postCommentReadRepository.findReadAtBatch(viewer, postIds);
        List<UUID> withoutMarker = new java.util.ArrayList<>();
        List<UUID> withMarker = new java.util.ArrayList<>();
        for (UUID postId : postIds) {
            if (postId == null) continue;
            if (readAt.get(postId) != null) withMarker.add(postId); else withoutMarker.add(postId);
        }
        java.util.Map<UUID, Long> result = new java.util.HashMap<>();
        if (!withoutMarker.isEmpty()) result.putAll(messageRepository.countUnreadCommentsAll(viewer, withoutMarker));
        if (!withMarker.isEmpty()) result.putAll(messageRepository.countUnreadCommentsAfterRead(viewer, withMarker));
        return result;
    }

    /** Read-поля по lastReadAt участников: прочитал тот, у кого lastReadAt >= createdAt сообщения. */
    @Transactional(readOnly = true)
    public ReadStats readStats(UUID chatId, UUID currentUserId, Message message) {
        List<ChatParticipant> participants = chatRepository.findParticipants(chatId);
        return readStats(message, participants, currentUserId);
    }

    /** То же, но с уже загруженными участниками (для батч-маппинга ленты без N+1, #12). */
    public ReadStats readStats(Message message, List<ChatParticipant> participants, UUID currentUserId) {
        ChatParticipant mine = participants.stream()
                .filter(p -> p.getUserId().equals(currentUserId)).findFirst().orElse(null);
        boolean readByMe = message.getSenderId().equals(currentUserId)
                || (mine != null && mine.getLastReadAt() != null && !mine.getLastReadAt().isBefore(message.getCreatedAt()));
        List<ChatParticipant> others = participants.stream()
                .filter(p -> !p.getUserId().equals(message.getSenderId())).toList();
        long readCount = others.stream()
                .filter(p -> p.getLastReadAt() != null && !p.getLastReadAt().isBefore(message.getCreatedAt()))
                .count();
        boolean isReadByAll = others.isEmpty() || readCount == others.size();
        return new ReadStats(readByMe, readCount, isReadByAll);
    }

    /** Участники чата (для батч-маппинга ленты, #12). */
    @Transactional(readOnly = true)
    public List<ChatParticipant> getParticipants(UUID chatId) {
        return chatRepository.findParticipants(chatId);
    }

    /** Кто прочитал сообщение — виден отправителю. */
    @Transactional(readOnly = true)
    public ReadReceipts getReadReceipts(UUID currentUserId, UUID chatId, UUID messageId) {
        Message message = requireMessageInChat(chatId, messageId);
        requireParticipant(chatId, currentUserId);
        if (!message.getSenderId().equals(currentUserId)) {
            throw ApiException.forbidden("read receipts are visible only to the sender");
        }
        List<ReaderInfo> readBy = new java.util.ArrayList<>();
        List<ReaderInfo> unreadBy = new java.util.ArrayList<>();
        for (ChatParticipant p : chatRepository.findParticipants(chatId)) {
            if (p.getUserId().equals(message.getSenderId())) continue;
            ReaderInfo info = new ReaderInfo(p.getUserId(), p.getLastReadAt());
            if (p.getLastReadAt() != null && !p.getLastReadAt().isBefore(message.getCreatedAt())) {
                readBy.add(info);
            } else {
                unreadBy.add(info);
            }
        }
        return new ReadReceipts(messageId, readBy, unreadBy);
    }

    /** #313: сколько истёкших SECRET-сообщений удалять за один проход (остальные — следующим, через минуту). */
    static final int CLEANUP_BATCH = 500;

    /**
     * По расписанию (~раз в минуту): удалить истекшие SECRET-сообщения и их шифрованные файлы.
     * #313: порцией не больше [CLEANUP_BATCH] (раньше — все разом, одной длинной транзакцией), файлы — после коммита.
     */
    @Transactional
    @Scheduled(fixedDelay = 60_000)
    public int cleanupExpiredSecretMessages() {
        Instant now = Instant.now();
        List<Message> expired = messageRepository.findExpiredSecretMessages(now, CLEANUP_BATCH);
        List<String> files = new java.util.ArrayList<>();
        int deleted = 0;
        for (Message message : expired) {
            for (Attachment attachment : attachmentRepository.findByMessageId(message.getId())) {
                files.add(attachment.getStorageKey());
                if (attachment.getProcessedStorageKey() != null) {
                    files.add(attachment.getProcessedStorageKey());
                }
                attachmentRepository.delete(attachment);
            }
            messageRepository.deleteNotificationsByMessageId(message.getId());
            messageRepository.delete(message);
            deleted++;
        }
        if (deleted > 0) {
            log.info("cleaned up {} expired secret messages", deleted);
        }
        // файлы — после коммита: дисковый I/O не держит транзакцию, а откат не оставит строк без файлов
        if (!files.isEmpty()) {
            Runnable removeFiles = () -> files.forEach(this::deleteFileQuietly);
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
                org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                        new org.springframework.transaction.support.TransactionSynchronization() {
                            @Override public void afterCommit() { removeFiles.run(); }
                        });
            } else removeFiles.run();
        }
        return deleted;
    }

    private void deleteFileQuietly(String storageKey) {
        try {
            fileStorage.delete(storageKey);
        } catch (RuntimeException e) {
            log.warn("failed to delete expired secret file {}: {}", storageKey, e.getMessage());
        }
    }

    @Transactional
    public Message editOwn(UUID currentUserId, UUID chatId, UUID messageId, String newBody) {
        Message message = requireMessageInChat(chatId, messageId);
        requireAuthor(message, currentUserId);
        Chat chat = requireEditable(message, chatId);
        requireAllowed(chat, currentUserId, ru.spiritus.domain.ChatRestriction.Kind.MESSAGE);
        String trimmed = newBody == null ? null : newBody.trim();
        requireBodyLength(trimmed, false);
        if ((trimmed == null || trimmed.isEmpty())
                && attachmentRepository.findByMessageId(messageId).isEmpty()) {
            throw ApiException.validation("body must not be blank without attachments");
        }
        try {
            message.edit(newBody, Instant.now());
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        Message saved = messageRepository.save(message);
        // #25: набор упоминаний следует за новым текстом (правки SECRET запрещены выше).
        syncMentions(messageId, chat, currentUserId, saved.getBody());
        scheduleLinkPreview(chatId, messageId, currentUserId, saved.getBody());
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_UPDATED, chatId, currentUserId, messageId, saved.getEditedAt()));
        try {
            // #748: боту — edited_message / edited_channel_post (после коммита; сбой не ломает правку)
            publishToBotAfterCommit(chat, saved, currentUserId, saved.getEditedAt() == null ? Instant.now() : saved.getEditedAt());
        } catch (RuntimeException e) {
            log.warn("failed to route edited message {} to bots: {}", messageId, e.getMessage());
        }
        return saved;
    }

    /** Общие запреты правки (звонок, контакт, SECRET); возвращает чат. Вынесено из editOwn без смены поведения. */
    private Chat requireEditable(Message message, UUID chatId) {
        UUID messageId = message.getId();
        if (calls != null && calls.existsByMessageId(messageId)) {
            throw ApiException.conflict("call messages cannot be edited"); // #465: бабл звонка — служебный
        }
        if (message.getContactUserId() != null) {
            throw ApiException.validation("contact messages cannot be edited"); // #586
        }
        Chat chat = requireChat(chatId);
        if (chat.isSecret()) {
            // Правка шифротекста без нового nonce = повтор nonce в AES-GCM; клиенту проще удалить и отправить заново.
            throw ApiException.validation("secret messages cannot be edited");
        }
        return chat;
    }

    private static void requireMarkupSize(String replyMarkup) {
        if (replyMarkup != null
                && replyMarkup.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_REPLY_MARKUP_BYTES) {
            throw ApiException.validation("reply_markup is too long (max " + MAX_REPLY_MARKUP_BYTES + " bytes)");
        }
    }

    /**
     * #696: правка своего сообщения ботом. newBody == null — менять только кнопки; markup == null — кнопки сняты
     * (как в Telegram). Не своё/удалённое/служебное — 400 «message can't be edited»; без изменений — 400
     * «message is not modified». Событие message.updated — как у правки человеком.
     */
    @Transactional
    public Message editByBot(UUID botId, UUID chatId, UUID messageId, String newBody, String markup) {
        requireMarkupSize(markup);
        requireParticipant(chatId, botId);
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(chatId) && !m.isDeleted() && botId.equals(m.getSenderId()))
                .orElseThrow(() -> ApiException.validation("message can't be edited"));
        Chat chat;
        try {
            chat = requireEditable(message, chatId);
        } catch (ApiException e) {
            throw ApiException.validation("message can't be edited");
        }
        String newMarkup = markup == null || markup.isBlank() ? null : markup;
        String body = message.getBody();
        if (newBody != null) {
            String trimmed = newBody.trim();
            requireBodyLength(trimmed, false);
            if (trimmed.isEmpty() && attachmentRepository.findByMessageId(messageId).isEmpty()) {
                throw ApiException.validation("message text is empty");
            }
            body = newBody;
        }
        boolean sameBody = java.util.Objects.equals(message.getBody(), body == null ? null : body.trim().isEmpty() ? null : body.trim());
        if (sameBody && java.util.Objects.equals(message.getReplyMarkup(), newMarkup)) {
            throw ApiException.validation("message is not modified");
        }
        Instant now = Instant.now();
        // Правка одних кнопок (листание страниц) не ставит «изменено» — как в Telegram.
        if (!sameBody) {
            try {
                message.edit(body, now);
            } catch (IllegalArgumentException e) {
                throw ApiException.validation(e.getMessage());
            }
        }
        message.withReplyMarkup(newMarkup);
        Message saved = messageRepository.save(message);
        if (!sameBody) {
            syncMentions(messageId, chat, botId, saved.getBody());
            scheduleLinkPreview(chatId, messageId, botId, saved.getBody());
        }
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_UPDATED, chatId, botId, messageId, now));
        return saved;
    }

    /**
     * #696: удаление ботом. Своё — всегда; чужое — только админу группы/канала. Нет такого — 400
     * «message to delete not found», нельзя — 400 «message can't be deleted».
     */
    @Transactional
    public void deleteByBot(UUID botId, UUID chatId, UUID messageId) {
        requireParticipant(chatId, botId);
        Message message = messageRepository.findById(messageId)
                .filter(m -> m.getChatId().equals(chatId) && !m.isDeleted())
                .orElseThrow(() -> ApiException.validation("message to delete not found"));
        try {
            requireCanDelete(message, botId);
        } catch (ApiException e) {
            throw ApiException.validation("message can't be deleted");
        }
        deleteOwn(botId, chatId, messageId);
    }

    private LinkPreviewService linkPreviews;

    /** #19: сервис превью необязателен (юнит-тесты без него); строится в фоне после коммита, отправку не задерживает. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setLinkPreviews(LinkPreviewService s) { this.linkPreviews = s; }

    private void scheduleLinkPreview(UUID chatId, UUID messageId, UUID actorId, String body) {
        LinkPreviewService svc = linkPreviews;
        if (svc == null) return;
        Runnable task = () -> svc.submit(chatId, messageId, actorId, body);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { task.run(); }
                    });
        } else {
            task.run();
        }
    }

    /** #19: удалённому сообщению превью и файл картинки не нужны (после коммита). */
    private void removeLinkPreviewAfterCommit(UUID messageId) {
        LinkPreviewService svc = linkPreviews;
        if (svc == null) return;
        Runnable task = () -> svc.remove(messageId);
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { task.run(); }
                    });
        } else {
            task.run();
        }
    }

    /** Удалить сообщение: своё — всегда; #274: чужое — владелец или администратор группы/канала. */
    @Transactional
    public Message deleteOwn(UUID currentUserId, UUID chatId, UUID messageId) {
        Message message = requireMessageInChat(chatId, messageId);
        requireCanDelete(message, currentUserId);
        message.softDelete(Instant.now());
        Message saved = messageRepository.save(message);
        removeLinkPreviewAfterCommit(messageId);
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.MESSAGE_DELETED, chatId, currentUserId, messageId, Instant.now()));
        return saved;
    }

    /** Одно сообщение чата для участника — клиент подтягивает его по событию message.updated/deleted (#4). */
    @Transactional(readOnly = true)
    public Message getMessage(UUID currentUserId, UUID chatId, UUID messageId) {
        requireParticipant(chatId, currentUserId);
        Message message = requireMessageInChat(chatId, messageId);
        if (message.isExpired(Instant.now())) {
            throw ApiException.notFound("message not found");
        }
        return message;
    }

    /**
     * «Печатает…» (#4): ничего не хранит, только публикует chat.typing. В канале — только тем,
     * кто может писать посты; подписчики там не печатают в общую ленту.
     */
    public void typing(UUID currentUserId, UUID chatId) {
        Chat chat = requireChat(chatId);
        ChatParticipant participant = requireParticipant(chatId, currentUserId);
        if (chat.isChannel() && !participant.getRole().canWriteToChannel()) {
            return;
        }
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_TYPING, chatId, currentUserId, null, Instant.now()));
    }

    /** lastReadAt = upTo (или now), идемпотентно — только вперёд. */
    @Transactional
    public void markRead(UUID currentUserId, UUID chatId, Instant upTo) {
        ChatParticipant participant = requireParticipant(chatId, currentUserId);
        Instant target = upTo == null ? Instant.now() : upTo;
        Instant now = Instant.now();
        if (target.isAfter(now)) target = now;
        participant.markRead(target);
        chatRepository.saveParticipant(participant);
        // Прочтение закрывает уведомления чата: SSE-снапшот при переподключении их больше не отдаёт.
        messageRepository.markNotificationsRead(currentUserId, chatId, target);
        // Собеседники обновляют галочки, мои другие устройства — счётчик непрочитанных (#4).
        messageEventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_READ, chatId, currentUserId, null, participant.getLastReadAt()));
    }

    private void requireWriteRight(Chat chat, ChatParticipant participant, boolean isComment) {
        if (!chat.isChannel()) {
            return;
        }
        if (!isComment) {
            if (!participant.getRole().canWriteToChannel()) {
                throw ApiException.forbidden("subscribers cannot post to a channel");
            }
        } else if (participant.getRole() == ru.spiritus.domain.ParticipantRole.SUBSCRIBER && !chat.isAllowComments()) {
            throw ApiException.forbidden("comments are disabled in this channel");
        }
    }

    private void validateParent(Chat chat, UUID parentMessageId) {
        if (parentMessageId == null) return;
        if (!chat.isChannel()) {
            throw ApiException.validation("parentMessageId is allowed only for channel post comments");
        }
        Message parent = requireMessageInChat(chat.getId(), parentMessageId);
        if (parent.getParentMessageId() != null) {
            throw ApiException.validation("cannot comment on a comment");
        }
        if (parent.isDeleted()) {
            throw ApiException.validation("cannot comment on a deleted post");
        }
    }

    private void validateReplyTo(Chat chat, UUID parentMessageId, UUID replyToMessageId) {
        if (replyToMessageId == null) return;
        Message target = requireMessageInChat(chat.getId(), replyToMessageId);
        if (target.isDeleted() || target.isExpired(Instant.now())) {
            throw ApiException.validation("cannot reply to a deleted message");
        }
        // Ответ живёт в той же ленте: в комментариях — только на комментарий этого же поста.
        if (!Objects.equals(target.getParentMessageId(), parentMessageId)) {
            throw ApiException.validation("reply target is in another thread");
        }
    }

    /**
     * Цитата для ответа (#8): сообщение, на которое отвечают, если оно ещё есть. Удалённое возвращается
     * как есть (клиент покажет «Сообщение удалено»), физически удалённое/истёкшее — пусто.
     */
    /**
     * #204: цели ответов для страницы сообщений одним запросом: replyToMessageId → сообщение
     * (только из того же чата и не истёкшие — те же правила, что у findReplyTarget).
     */
    public java.util.Map<UUID, Message> findReplyTargets(java.util.Collection<Message> messages) {
        java.util.Map<UUID, UUID> chatByReply = new java.util.HashMap<>();
        for (Message m : messages) {
            if (m.getReplyToMessageId() != null) chatByReply.putIfAbsent(m.getReplyToMessageId(), m.getChatId());
        }
        if (chatByReply.isEmpty()) return java.util.Map.of();
        Instant now = Instant.now();
        java.util.Map<UUID, Message> result = new java.util.HashMap<>();
        for (Message t : messageRepository.findAllById(chatByReply.keySet())) {
            if (t.getChatId().equals(chatByReply.get(t.getId())) && !t.isExpired(now)) result.put(t.getId(), t);
        }
        return result;
    }

    public java.util.Optional<Message> findReplyTarget(Message message) {
        if (message.getReplyToMessageId() == null) return java.util.Optional.empty();
        return messageRepository.findById(message.getReplyToMessageId())
                .filter(m -> m.getChatId().equals(message.getChatId()))
                .filter(m -> !m.isExpired(Instant.now()));
    }

    /**
     * #25/#27: разобрать @ник из текста и записать упоминания именно участников чата (не автора).
     * Упоминания есть только в групповых чатах и каналах: в DIRECT/SECRET/SELF «@ник» — обычный текст,
     * старые строки при правке при этом очищаются (replace пустым набором).
     */
    /** #156: отклоняем слишком длинный текст — защита от нагрузки на БД и ленту. */
    private static void requireBodyLength(String body, boolean secret) {
        int max = secret ? MAX_SECRET_BODY_LENGTH : MAX_BODY_LENGTH;
        if (body != null && body.length() > max) {
            throw ApiException.validation("body is too long (max " + max + " characters)");
        }
    }

    private void syncMentions(UUID messageId, Chat chat, UUID senderId, String body) {
        UUID chatId = chat.getId();
        if (!chat.isGroup() && !chat.isChannel()) {
            mentionRepository.replaceForMessage(messageId, java.util.Set.of(), Instant.now());
            return;
        }
        java.util.List<String> tokens = MentionParser.extractTokens(body);
        java.util.Set<UUID> mentioned = new java.util.LinkedHashSet<>();
        if (!tokens.isEmpty()) {
            java.util.Set<UUID> participantIds = chatRepository.findParticipants(chatId).stream()
                    .map(ChatParticipant::getUserId).collect(java.util.stream.Collectors.toSet());
            // #313: все @-токены — одним запросом, а не по запросу на токен
            for (var u : userRepository.findByUsernamesIgnoreCase(tokens)) {
                if (!u.getId().equals(senderId) && participantIds.contains(u.getId())) {
                    mentioned.add(u.getId());
                }
            }
        }
        mentionRepository.replaceForMessage(messageId, mentioned, Instant.now());
    }

    private CursorPage toPage(List<Message> rows, int limit) {
        boolean hasMore = rows.size() > limit;
        List<Message> items = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = null;
        if (hasMore && !items.isEmpty()) {
            Message last = items.get(items.size() - 1);
            nextCursor = encodeCursor(last.getCreatedAt(), last.getId());
        }
        return new CursorPage(items, nextCursor);
    }

    record CursorPosition(Instant at, UUID id) {}

    static CursorPosition decodeCursor(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return new CursorPosition(null, null);
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|", 2);
            return new CursorPosition(Instant.parse(parts[0]),
                    parts.length > 1 && !parts[1].isBlank() ? UUID.fromString(parts[1]) : null);
        } catch (RuntimeException e) {
            throw ApiException.validation("invalid cursor");
        }
    }

    static String encodeCursor(Instant at, UUID id) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((at.toString() + "|" + id).getBytes(StandardCharsets.UTF_8));
    }

    private Message requireMessageInChat(UUID chatId, UUID messageId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> ApiException.notFound("message"));
        if (!message.getChatId().equals(chatId)) {
            throw ApiException.notFound("message");
        }
        return message;
    }

    /** #274: своё сообщение — автор; чужое — OWNER/ADMIN группы или канала (модерация, в т.ч. комментариев). */
    private void requireCanDelete(Message message, UUID currentUserId) {
        if (message.getSenderId().equals(currentUserId)) return;
        Chat chat = requireChat(message.getChatId());
        boolean moderated = chat.getType() == ru.spiritus.domain.ChatType.GROUP || chat.getType() == ru.spiritus.domain.ChatType.CHANNEL;
        boolean moderator = chatRepository.findParticipant(message.getChatId(), currentUserId)
                .map(p -> p.getRole().canModerateComments()).orElse(false);
        if (!moderated || !moderator) throw ApiException.forbidden("can edit or delete only own messages");
    }

    private void requireAuthor(Message message, UUID currentUserId) {
        if (!message.getSenderId().equals(currentUserId)) {
            throw ApiException.forbidden("can edit or delete only own messages");
        }
    }

    private Chat requireChat(UUID chatId) {
        return chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
    }

    private ChatParticipant requireParticipant(UUID chatId, UUID userId) {
        requireChat(chatId);
        return chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
    }
}
