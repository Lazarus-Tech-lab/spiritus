package ru.spiritus.web.mapper;

import org.springframework.stereotype.Component;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.PushRegistration;
import ru.spiritus.domain.User;
import ru.spiritus.web.dto.AttachmentWebDtos;
import ru.spiritus.web.dto.ChatWebDtos;
import ru.spiritus.web.dto.MessageWebDtos;
import ru.spiritus.web.dto.StickerWebDtos;
import ru.spiritus.web.dto.UserWebDtos;

import java.util.List;
import java.util.UUID;

/** Маппинг домен -> web DTO строго по полям схемы. Профили обогащаются аватаркой/статусом/онлайном при чтении. */
@Component
public class ApiMapper {
    /** #405: фоны чатов от администраторов. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ru.spiritus.application.port.out.ChatWallpaperRepository wallpaperRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ru.spiritus.application.port.out.ChatRestrictionRepository restrictionRepository;

    private final AttachmentService attachmentService;
    private final UserService userService;
    private final MessageService messageService;

    public ApiMapper(AttachmentService attachmentService, UserService userService, MessageService messageService,
                     ru.spiritus.application.service.ReactionService reactionService) {
        this.attachmentService = attachmentService;
        this.userService = userService;
        this.messageService = messageService;
        this.reactionService = reactionService;
    }

    private final ru.spiritus.application.service.ReactionService reactionService;

    /** #331: ссылка на текущее фото — по id фото. #332: для текущего зрителя — основное, публичное или null. */
    public String avatarUrl(User user) {
        UUID viewer = currentUserId();
        // #333: своё фото контакта важнее его фото и настроек приватности.
        String own = contacts == null ? null : contacts.avatarUrlFor(viewer, user.getId());
        if (own != null) return own;
        return avatarPrivacy == null ? avatarUrlOf(user) : avatarPrivacy.avatarUrlFor(viewer, user);
    }

    /** #333: имя пользователя для текущего зрителя (своё имя контакта, если задано). */
    public String displayName(User user) {
        return contacts == null ? user.getDisplayName() : contacts.nameFor(currentUserId(), user);
    }

    private String realName(User user) { return contacts == null ? null : contacts.realNameFor(currentUserId(), user); }

    private ru.spiritus.application.service.ContactOverrideService contacts;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setContacts(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.ContactOverrideService s) { this.contacts = s; }

    private ru.spiritus.application.service.AvatarPrivacyService avatarPrivacy;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setAvatarPrivacy(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.AvatarPrivacyService s) { this.avatarPrivacy = s; }

    public static String avatarUrlOf(User user) {
        String key = user.getAvatarStorageKey();
        if (key == null) return null;
        UUID photoId = ru.spiritus.domain.UserPhoto.idFromKey(key);
        return photoId == null ? "/api/public/avatars/" + user.getId() : photoUrl(user.getId(), photoId);
    }

    public static String photoUrl(UUID userId, UUID photoId) { return "/api/public/avatars/" + userId + "/photos/" + photoId; }

    /** #82: публичный URL аватарки чата (GROUP/CHANNEL), отдаётся без токена. */
    public String chatAvatarUrl(ru.spiritus.domain.Chat chat) {
        return chat.getAvatarStorageKey() == null ? null : "/api/public/chats/" + chat.getId() + "/avatar";
    }

    public UserWebDtos.UserResponse toUserResponse(UserService.ProfileView view) {
        User user = view.user();
        return new UserWebDtos.UserResponse(
                user.getId(), user.getUsername(), displayName(user),
                avatarUrl(user), user.getStatusText(), view.online(),
                user.isHuman() ? user.getLastSeenAt() : null, user.getUpdatedAt(), realName(user),
                userContacts != null && userContacts.inContactsFor(currentUserId(), user.getId()),
                // #334: «слушаю» — по правилам фото профиля (#332)
                view.nowPlaying() != null && (avatarPrivacy == null || avatarPrivacy.canSeeMain(currentUserId(), user))
                        ? view.nowPlaying() : null,
                user.getKind().name(), user.isBot(), user.isSystem(), view.botDescription());
    }

    private ru.spiritus.application.service.UserContactService userContacts;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setUserContacts(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.UserContactService s) { this.userContacts = s; }

    public UserWebDtos.UserResponse toUserResponse(User user, boolean online) {
        return toUserResponse(new UserService.ProfileView(user, online));
    }

    public AttachmentWebDtos.AttachmentResponse toAttachmentResponse(Attachment attachment) {
        var listen = listens == null ? null : listens.stateFor(attachment, currentUserId());
        return new AttachmentWebDtos.AttachmentResponse(
                attachment.getId(), attachment.getMessageId(), attachment.getUploaderId(), attachment.getKind().name(),
                attachment.getFileName(), attachment.getContentType(), attachment.getSizeBytes(), attachment.getDurationSec(),
                attachment.getStickerId(), attachment.getStickerPackId(), attachment.getProcessingStatus(),
                attachment.getProcessedContentType(), attachment.getProcessedSizeBytes(), attachment.getCreatedAt(),
                attachment.getWaveform(),
                listen == null ? null : listen.listenedByMe(), listen == null ? null : listen.listened(),
                transcriptionOf(attachment));
    }

    private ru.spiritus.application.service.VoiceListenService listens;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setListens(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.VoiceListenService s) { this.listens = s; }

    /** #351: вложения с прослушиваниями — одним запросом на набор. #371: и расшифровки. */
    private List<Attachment> withListens(List<Attachment> list) {
        if (listens != null) listens.prefetch(list, currentUserId());
        if (transcriptions != null) transcriptions.prefetch(list);
        return list;
    }

    private ru.spiritus.application.service.TranscriptionService transcriptions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setTranscriptions(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.TranscriptionService s) { this.transcriptions = s; }

    private AttachmentWebDtos.TranscriptionResponse transcriptionOf(Attachment a) {
        var s = transcriptions == null ? null : transcriptions.stateFor(a);
        return s == null ? null : new AttachmentWebDtos.TranscriptionResponse(s.status(), s.text());
    }

    public MessageWebDtos.MessageResponse toMessageResponse(Message message) {
        List<AttachmentWebDtos.AttachmentResponse> attachments = attachmentService.forMessage(message.getId())
                .stream().map(this::toAttachmentResponse).toList();
        return toMessageResponse(message, attachments);
    }

    public MessageWebDtos.MessageResponse toMessageResponse(Message message, List<AttachmentWebDtos.AttachmentResponse> attachments) {
        MessageService.ReadStats stats = readStats(message);
        // #83: одиночный путь — один батч-запрос на id сообщения (не для ленты, там батч в toMessageResponses).
        UUID viewer = currentUserId();
        long unreadComments = viewer == null ? 0
                : messageService.unreadCommentsByPostIds(viewer, List.of(message.getId())).getOrDefault(message.getId(), 0L);
        return toMessageResponse(message, attachments, messageService.countComments(message.getId()), unreadComments, stats, reactions(message), null, null, null, null);
    }

    /** Батч-маппинг ленты/истории: вложения, реакции, счётчики комментариев и статистика прочтений — одним заходом (#12). */
    public List<MessageWebDtos.MessageResponse> toMessageResponses(List<Message> messages) {
        if (messages == null || messages.isEmpty()) return List.of();
        List<UUID> ids = messages.stream().map(Message::getId).toList();
        UUID viewer = currentUserId();

        java.util.Map<UUID, List<AttachmentWebDtos.AttachmentResponse>> attachmentsByMessage = withListens(attachmentService.forMessages(ids)).stream()
                .map(this::toAttachmentResponse)
                .collect(java.util.stream.Collectors.groupingBy(AttachmentWebDtos.AttachmentResponse::messageId));
        java.util.Map<UUID, Long> commentCounts = messageService.countCommentsByPostIds(ids);
        // #83: непрочитанные комментарии под постами — одним батч-запросом на страницу.
        java.util.Map<UUID, Long> unreadComments = viewer == null ? java.util.Map.of()
                : messageService.unreadCommentsByPostIds(viewer, ids);
        java.util.Map<UUID, List<ru.spiritus.application.service.ReactionService.ReactionSummary>> reactionsByMessage =
                viewer == null ? java.util.Map.of() : reactionService.summaries(ids, viewer);
        // Участники нужны для статистики прочтений; на страницу обычно один чат, но запрос на каждый уникальный.
        // #204: превью ответов страницы — тремя запросами на всю страницу, а не по 3–4 на сообщение.
        java.util.Map<UUID, MessageWebDtos.ReplyPreview> replies = replyPreviews(messages);
        // #327: опросы страницы — батчем (кэш запроса, дальше toMessageResponse берёт оттуда).
        if (polls != null) polls.forMessages(ids, viewer);
        if (callService != null) callService.prefetch(ids); // #465: баблы звонков страницы — одним запросом
        if (chatInvites != null) chatInvites.prefetch(ids); // #572: карточки-приглашения — одним запросом
        // #586: пользователи карточек-контактов страницы — одним батчем
        java.util.Map<UUID, UserService.ProfileView> contactViews = userService.getProfileViews(messages.stream()
                .map(Message::getContactUserId).filter(java.util.Objects::nonNull).distinct().toList());
        // #700: боты «via @bot» страницы — одним батчем (пусто — ни одного запроса)
        java.util.Map<UUID, UserService.ProfileView> viaBotViews = userService.getProfileViews(messages.stream()
                .map(Message::getViaBotId).filter(java.util.Objects::nonNull).distinct().toList());
        java.util.Map<UUID, ru.spiritus.domain.LinkPreview> previewsByMessage = linkPreviews == null ? java.util.Map.of() : linkPreviews.findAll(ids);
        java.util.Map<UUID, List<ChatParticipant>> participantsByChat = viewer == null ? java.util.Map.of()
                : messages.stream().map(Message::getChatId).distinct()
                    .collect(java.util.stream.Collectors.toMap(id -> id, messageService::getParticipants));

        return messages.stream().map(message -> {
            List<AttachmentWebDtos.AttachmentResponse> attachments = attachmentsByMessage.getOrDefault(message.getId(), List.of());
            long comments = commentCounts.getOrDefault(message.getId(), 0L);
            long unread = unreadComments.getOrDefault(message.getId(), 0L);
            List<MessageWebDtos.ReactionResponse> reactions = reactionsByMessage.getOrDefault(message.getId(), List.of()).stream()
                    .map(r -> new MessageWebDtos.ReactionResponse(r.emoji(), r.count(), r.mine(), r.userIds())).toList();
            List<ChatParticipant> participants = participantsByChat.getOrDefault(message.getChatId(), List.of());
            MessageService.ReadStats stats = viewer == null
                    ? new MessageService.ReadStats(false, 0, false)
                    : messageService.readStats(message, participants, viewer);
            return toMessageResponse(message, attachments, comments, unread, stats, reactions, replies, previewsByMessage, contactViews, viaBotViews);
        }).toList();
    }

    private MessageWebDtos.MessageResponse toMessageResponse(Message message, List<AttachmentWebDtos.AttachmentResponse> attachments,
                                                             long commentCount, long unreadCommentCount, MessageService.ReadStats stats,
                                                             List<MessageWebDtos.ReactionResponse> reactions,
                                                             java.util.Map<UUID, MessageWebDtos.ReplyPreview> preloadedReplies,
                                                             java.util.Map<UUID, ru.spiritus.domain.LinkPreview> previews,
                                                             java.util.Map<UUID, UserService.ProfileView> contactViews,
                                                             java.util.Map<UUID, UserService.ProfileView> viaBots) {
        boolean deleted = message.isDeleted();
        // У удалённого сообщения скрываем не только текст, но и вложения/стикер.
        List<AttachmentWebDtos.AttachmentResponse> safeAttachments = attachments == null || deleted ? List.of() : attachments;
        var sticker = safeAttachments.stream()
                .filter(a -> "STICKER".equals(a.kind()))
                .findFirst().orElse(null);
        return new MessageWebDtos.MessageResponse(
                message.getId(), message.getChatId(), message.getSenderId(),
                deleted ? null : message.getBody(),
                message.getParentMessageId(), message.getForwardedFromMessageId(),
                message.getForwardedFromUserId(), message.getForwardedFromNickname(),
                message.getCreatedAt(), message.getEditedAt(), message.getDeletedAt(),
                deleted, commentCount, unreadCommentCount,
                message.getNonce(), message.getExpiresAt(),
                sticker == null ? null : sticker.stickerId(),
                sticker == null ? null : sticker.stickerPackId(),
                stats.readByMe(), stats.readCount(), stats.isReadByAll(),
                safeAttachments,
                message.getReplyToMessageId(),
                deleted ? null : (preloadedReplies != null && preloadedReplies.containsKey(message.getId())
                        ? preloadedReplies.get(message.getId()) : toReplyPreview(message)),
                deleted ? List.of() : reactions,
                deleted ? null : poll(message),
                deleted ? null : linkPreview(message, previews),
                deleted ? null : callInfo(message),
                deleted ? null : message.getQuoteText(),
                deleted ? null : message.getQuoteOffset(),
                message.getTopicId(),
                deleted ? null : inviteInfo(message),
                deleted ? null : contactInfo(message, contactViews),
                deleted ? null : replyMarkup(message),
                message.getChatSeq() == null ? 0L : message.getChatSeq(),
                deleted ? null : viaBot(message, viaBots));
    }

    /** #700: «via @bot» — из батча страницы (viaBots != null) или одним запросом на одиночный путь. */
    private MessageWebDtos.ViaBot viaBot(Message message, java.util.Map<UUID, UserService.ProfileView> batch) {
        UUID id = message.getViaBotId();
        if (id == null) return null;
        // батч (лента, список чатов) уже содержит via-ботов страницы; запрос по одному — только на одиночном пути
        UserService.ProfileView view = batch != null ? batch.get(id) : userService.getProfileViews(List.of(id)).get(id);
        return view == null ? null : new MessageWebDtos.ViaBot(id, view.user().getUsername());
    }

    /** #690: reply_markup как JSON-объект (как хранится; битый JSON не ломает ленту). */
    private com.fasterxml.jackson.databind.JsonNode replyMarkup(Message message) {
        String raw = message.getReplyMarkup();
        if (raw == null || raw.isBlank()) return null;
        try {
            return JSON.readTree(raw);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    /** #586: карточка контакта; имя/аватар/inContacts — глазами текущего зрителя (override, приватность аватара). */
    private MessageWebDtos.ContactInfo contactInfo(Message message, java.util.Map<UUID, UserService.ProfileView> views) {
        UUID target = message.getContactUserId();
        if (target == null || message.getNonce() != null) return null;
        UserService.ProfileView view = views != null ? views.get(target)
                : userService.getProfileViews(List.of(target)).get(target);
        if (view == null) return null;
        User u = view.user();
        return new MessageWebDtos.ContactInfo(u.getId(), u.getUsername(), displayName(u), avatarUrl(u), u.getUpdatedAt(),
                userContacts != null && userContacts.inContactsFor(currentUserId(), u.getId()),
                u.getKind().name(), u.isBot(), u.isSystem());
    }

    private ru.spiritus.application.service.ChatInviteService chatInvites;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setChatInvites(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.ChatInviteService s) { this.chatInvites = s; }

    /** #572: карточка-приглашение (из батча страницы или одним запросом). */
    private MessageWebDtos.InviteInfo inviteInfo(Message message) {
        if (chatInvites == null || message.getNonce() != null || message.getForwardedFromMessageId() != null) return null;
        var card = chatInvites.findByMessage(message.getId());
        if (card == null) return null;
        var chat = card.chat();
        var i = card.invite();
        return new MessageWebDtos.InviteInfo(chat.getId(), chat.getType().name(), chat.getTitle(), chatAvatarUrl(chat),
                i.getRole().name(), card.status().name(), i.getExpiresAt(), i.getUserId());
    }

    private ru.spiritus.application.service.CallService callService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setCallService(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.CallService s) { this.callService = s; }

    /** #465: итог звонка для бабла (из батча страницы или одним запросом). */
    private MessageWebDtos.CallInfo callInfo(Message message) {
        if (callService == null || message.getNonce() != null) return null;
        ru.spiritus.domain.Call c = callService.findByMessage(message.getId());
        if (c == null) return null;
        return new MessageWebDtos.CallInfo(c.getId(), c.getState().name(), c.getReason() == null ? null : c.getReason().name(),
                c.isVideo() || c.isVideoUsed(), c.durationSec());
    }

    private ru.spiritus.application.service.LinkPreviewService linkPreviews;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setLinkPreviews(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.LinkPreviewService s) { this.linkPreviews = s; }

    /** #19: превью ссылки (из батча страницы или одним запросом). */
    private MessageWebDtos.LinkPreviewResponse linkPreview(Message message, java.util.Map<UUID, ru.spiritus.domain.LinkPreview> batch) {
        if (linkPreviews == null || message.getNonce() != null) return null;
        ru.spiritus.domain.LinkPreview p = batch != null ? batch.get(message.getId()) : linkPreviews.find(message.getId()).orElse(null);
        if (p == null) return null;
        String image = p.imageStorageKey() == null ? null
                : "/api/chats/" + message.getChatId() + "/messages/" + message.getId() + "/link-preview/image";
        return new MessageWebDtos.LinkPreviewResponse(p.url(), p.title(), p.description(), p.siteName(), image);
    }

    /** #327: опрос сообщения для зрителя (из кэша страницы или одним заходом). */
    private MessageWebDtos.PollResponse poll(Message message) {
        if (polls == null) return null;
        var v = polls.forMessage(message.getId(), currentUserId());
        if (v == null) return null;
        return new MessageWebDtos.PollResponse(v.id(), v.kind(), v.question(), v.multiple(), v.anonymous(), v.closed(), v.voters(),
                v.options().stream().map(o -> new MessageWebDtos.PollOptionResponse(o.id(), o.text(), o.votes(), o.chosen(), o.doneBy(), o.doneAt())).toList());
    }

    private ru.spiritus.application.service.PollService polls;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setPolls(@org.springframework.context.annotation.Lazy ru.spiritus.application.service.PollService s) { this.polls = s; }

    private List<MessageWebDtos.ReactionResponse> reactions(Message message) {
        UUID viewer = currentUserId();
        return reactionService.summary(message.getId(), viewer).stream()
                .map(r -> new MessageWebDtos.ReactionResponse(r.emoji(), r.count(), r.mine(), r.userIds()))
                .toList();
    }

    private UUID currentUserId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof ru.spiritus.infrastructure.security.AuthenticatedUser p
                ? p.userId() : null;
    }

    private MessageWebDtos.ReplyPreview toReplyPreview(Message message) {
        return messageService.findReplyTarget(message).map(target -> {
            String kind = target.isDeleted() ? null : firstKind(attachmentService.forMessage(target.getId()));
            String name;
            try {
                name = displayName(userService.getProfileView(target.getSenderId()).user());
            } catch (RuntimeException e) {
                name = null;
            }
            return replyPreview(target, name, kind);
        }).orElse(null);
    }

    private static MessageWebDtos.ReplyPreview replyPreview(Message target, String senderName, String kind) {
        boolean targetDeleted = target.isDeleted();
        return new MessageWebDtos.ReplyPreview(target.getId(), target.getSenderId(), senderName,
                targetDeleted ? null : target.getBody(), targetDeleted ? null : target.getNonce(),
                targetDeleted ? null : kind, targetDeleted);
    }

    private static String firstKind(List<Attachment> attachments) {
        return attachments.stream()
                .map(a -> a.getKind() == null ? null : a.getKind().name())
                .filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
    }

    /**
     * #204: превью ответов для пачки сообщений: цели — одним запросом, их вложения — одним,
     * имена авторов — одним. Ключ — id ОТВЕЧАЮЩЕГО сообщения; значение null — цель исчезла.
     */
    private java.util.Map<UUID, MessageWebDtos.ReplyPreview> replyPreviews(List<Message> messages) {
        List<Message> replying = messages.stream()
                .filter(m -> !m.isDeleted() && m.getReplyToMessageId() != null).toList();
        if (replying.isEmpty()) return java.util.Map.of();
        java.util.Map<UUID, Message> targets = messageService.findReplyTargets(replying);
        List<UUID> liveTargetIds = targets.values().stream().filter(t -> !t.isDeleted()).map(Message::getId).toList();
        java.util.Map<UUID, List<Attachment>> attsByTarget = liveTargetIds.isEmpty() ? java.util.Map.of()
                : attachmentService.forMessages(liveTargetIds).stream()
                    .collect(java.util.stream.Collectors.groupingBy(Attachment::getMessageId));
        java.util.Map<UUID, UserService.ProfileView> senders = userService.getProfileViews(
                targets.values().stream().map(Message::getSenderId).collect(java.util.stream.Collectors.toSet()));
        java.util.Map<UUID, MessageWebDtos.ReplyPreview> result = new java.util.HashMap<>();
        for (Message m : replying) {
            Message target = targets.get(m.getReplyToMessageId());
            if (target == null) {
                result.put(m.getId(), null);
                continue;
            }
            UserService.ProfileView sender = senders.get(target.getSenderId());
            result.put(m.getId(), replyPreview(target,
                    sender == null ? null : displayName(sender.user()),
                    firstKind(attsByTarget.getOrDefault(target.getId(), List.of()))));
        }
        return result;
    }

    public MessageWebDtos.MessageResponse toLastMessageResponse(Message message) {
        if (message == null) return null;
        List<AttachmentWebDtos.AttachmentResponse> attachments = attachmentService.forMessage(message.getId())
                .stream().map(this::toAttachmentResponse).toList();
        return toMessageResponse(message, attachments);
    }

    public ChatWebDtos.ParticipantResponse toParticipantResponse(ChatParticipant participant) {
        return toParticipantResponse(participant, userService.getProfileView(participant.getUserId()));
    }

    /** #204: участник с заранее загруженным профилем (батч в списке чатов). */
    private ChatWebDtos.ParticipantResponse toParticipantResponse(ChatParticipant participant, UserService.ProfileView view) {
        User user = view.user();
        return new ChatWebDtos.ParticipantResponse(
                participant.getUserId(), user.getUsername(), displayName(user),
                avatarUrl(user), user.getStatusText(), view.online(), user.isHuman() ? user.getLastSeenAt() : null,
                participant.getLastReadAt(),
                participant.getRole().name(), participant.getJoinedAt(), user.getUpdatedAt(), realName(user),
                view.nowPlaying() != null && (avatarPrivacy == null || avatarPrivacy.canSeeMain(currentUserId(), user))
                        ? view.nowPlaying() : null,
                user.getKind().name(), user.isBot(), user.isSystem(), view.botDescription(), null);
    }

    public UserWebDtos.ChatFolderResponse toChatFolderResponse(UserService.ChatFolderView view) {
        var folder = view.folder();
        return new UserWebDtos.ChatFolderResponse(
                folder.getId(), folder.getUserId(), folder.getTitle(), folder.getColor(),
                folder.getSortOrder(), folder.getCreatedAt(), folder.getUpdatedAt(), view.chatCount());
    }

    /** #11: UnifiedPush-регистрация пользователя. */
    public UserWebDtos.PushRegistrationResponse toPushRegistrationResponse(PushRegistration registration) {
        return new UserWebDtos.PushRegistrationResponse(
                registration.getId(), registration.getEndpoint(), registration.getDistributor(), registration.getCreatedAt());
    }

    private MessageService.ReadStats readStats(Message message) {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof ru.spiritus.infrastructure.security.AuthenticatedUser principal)) {
            return new MessageService.ReadStats(false, 0, false);
        }
        try {
            return messageService.readStats(message.getChatId(), principal.userId(), message);
        } catch (RuntimeException e) {
            return new MessageService.ReadStats(false, 0, false);
        }
    }

    private MessageWebDtos.MessageResponse withoutBody(MessageWebDtos.MessageResponse r) {
        return new MessageWebDtos.MessageResponse(
                r.id(), r.chatId(), r.senderId(), null, r.parentMessageId(),
                r.forwardedFromMessageId(), r.forwardedFromUserId(), r.forwardedFromNickname(),
                r.createdAt(), r.editedAt(), r.deletedAt(), r.deleted(), r.commentCount(), r.unreadCommentCount(),
                r.nonce(), r.expiresAt(), r.stickerId(), r.stickerPackId(),
                r.readByMe(), r.readCount(), r.isReadByAll(), r.attachments(),
                r.replyToMessageId(), r.replyTo() == null ? null : new MessageWebDtos.ReplyPreview(
                        r.replyTo().id(), r.replyTo().senderId(), r.replyTo().senderDisplayName(),
                        null, null, r.replyTo().kind(), r.replyTo().deleted()),
                r.reactions(), null, r.linkPreview(), r.call(), null, null, r.topicId(), null, null, null, r.chatSeq(), r.viaBot());
    }

    public StickerWebDtos.StickerPackResponse toStickerPackResponse(ru.spiritus.application.service.StickerPackService.PackView view) {
        var pack = view.pack();
        return new StickerWebDtos.StickerPackResponse(
                pack.getId(), pack.getOwnerId(), pack.getTitle(), pack.getDescription(),
                pack.getPreviewStickerId(), pack.isPublic(), pack.getCreatedAt(), pack.getUpdatedAt(),
                view.stickerCount(), view.installedByMe(), pack.getKind());
    }

    public StickerWebDtos.StickerResponse toStickerResponse(ru.spiritus.domain.Sticker sticker) {
        return new StickerWebDtos.StickerResponse(
                sticker.getId(), sticker.getPackId(), sticker.getContentType(), sticker.getSizeBytes(),
                sticker.getWidth(), sticker.getHeight(), sticker.getEmoji(), sticker.getSortOrder(), sticker.getCreatedAt(),
                sticker.getName(), sticker.getEmojis(), sticker.getKeywords(), sticker.getRev());
    }

    /** #313: «Просмотры» — профили читателей одним запросом (раньше профиль на каждого). */
    public List<MessageWebDtos.ReaderInfoResponse> toReaderInfoResponses(List<MessageService.ReaderInfo> infos) {
        if (infos.isEmpty()) return List.of();
        var views = userService.getProfileViews(infos.stream().map(MessageService.ReaderInfo::userId).collect(java.util.stream.Collectors.toSet()));
        return infos.stream().map(info -> {
            var v = views.get(info.userId());
            if (v == null) return toReaderInfoResponse(info);
            return new MessageWebDtos.ReaderInfoResponse(info.userId(), v.user().getUsername(), displayName(v.user()), avatarUrl(v.user()), info.lastReadAt());
        }).toList();
    }

    public MessageWebDtos.ReaderInfoResponse toReaderInfoResponse(MessageService.ReaderInfo info) {
        var view = userService.getProfileView(info.userId());
        return new MessageWebDtos.ReaderInfoResponse(
                info.userId(), view.user().getUsername(), displayName(view.user()),
                avatarUrl(view.user()), info.lastReadAt());
    }

    /** #313 (P0 #4): одиночный чат — тем же батч-путём, что и список (раньше ~130 запросов на группу из 50). */
    public ChatWebDtos.ChatResponse toChatResponse(ChatService.ChatView view) {
        return toChatResponses(List.of(view)).get(0);
    }

    /** Батч-маппинг списка чатов: вложения/комментарии/реакции последних сообщений — одним заходом (#12). */
    public List<ChatWebDtos.ChatResponse> toChatResponses(List<ChatService.ChatView> views) {
        if (views == null || views.isEmpty()) return List.of();
        List<UUID> lastIds = views.stream().map(ChatService.ChatView::lastMessage)
                .filter(java.util.Objects::nonNull).map(Message::getId).distinct().toList();
        java.util.Map<UUID, List<AttachmentWebDtos.AttachmentResponse>> atts = lastIds.isEmpty() ? java.util.Map.of()
                : withListens(attachmentService.forMessages(lastIds)).stream().map(this::toAttachmentResponse)
                    .collect(java.util.stream.Collectors.groupingBy(AttachmentWebDtos.AttachmentResponse::messageId));
        java.util.Map<UUID, Long> commentCounts = lastIds.isEmpty() ? java.util.Map.of() : messageService.countCommentsByPostIds(lastIds);
        UUID viewer = currentUserId();
        java.util.Map<UUID, List<ru.spiritus.application.service.ReactionService.ReactionSummary>> reactionsByMessage =
                (viewer == null || lastIds.isEmpty()) ? java.util.Map.of() : reactionService.summaries(lastIds, viewer);
        if (callService != null && !lastIds.isEmpty()) callService.prefetch(lastIds); // #465
        if (chatInvites != null && !lastIds.isEmpty()) chatInvites.prefetch(lastIds); // #572
        if (polls != null && !lastIds.isEmpty()) polls.forMessages(lastIds, viewer); // #327: опросы последних сообщений — батчем
        // #204: превью ответов последних сообщений и профили всех участников — пачкой на весь список.
        java.util.Map<UUID, MessageWebDtos.ReplyPreview> replies = replyPreviews(views.stream().map(ChatService.ChatView::lastMessage)
                .filter(java.util.Objects::nonNull).toList());
        // #586: пользователи карточек-контактов в lastMessage идут в тот же батч.
        java.util.Set<UUID> profileIds = views.stream()
                .flatMap(v -> v.participants().stream()).map(ChatParticipant::getUserId)
                .collect(java.util.stream.Collectors.toCollection(java.util.HashSet::new));
        views.stream().map(ChatService.ChatView::lastMessage).filter(java.util.Objects::nonNull)
                .map(Message::getContactUserId).filter(java.util.Objects::nonNull).forEach(profileIds::add);
        // #700: «via @bot» последних сообщений (бот может не быть участником) — в тот же батч, без запроса на чат
        views.stream().map(ChatService.ChatView::lastMessage).filter(java.util.Objects::nonNull)
                .map(Message::getViaBotId).filter(java.util.Objects::nonNull).forEach(profileIds::add);
        java.util.Map<UUID, UserService.ProfileView> profiles = userService.getProfileViews(profileIds);
        // #313: закреплённые сообщения всего списка — одним батчем (раньше полный одиночный маппинг на каждый пин).
        List<Message> pins = views.stream().map(ChatService.ChatView::pinnedMessage).filter(java.util.Objects::nonNull).toList();
        java.util.Map<UUID, MessageWebDtos.MessageResponse> pinned = pins.isEmpty() ? java.util.Map.of()
                : toMessageResponses(pins).stream().collect(java.util.stream.Collectors.toMap(MessageWebDtos.MessageResponse::id, m -> m, (a, b) -> a));
        // #405: фоны чатов от администраторов и мои отказы — пачкой
        List<UUID> chatIds = views.stream().map(v -> v.chat().getId()).toList();
        java.util.Map<UUID, ru.spiritus.domain.ChatWallpaper> walls = wallpaperRepository == null ? java.util.Map.of() : wallpaperRepository.findByChatIds(chatIds);
        java.util.Set<UUID> hidden = wallpaperRepository == null || walls.isEmpty() ? java.util.Set.of() : wallpaperRepository.hiddenFor(viewer, walls.keySet());
        // #752: ограничения участников групп/каналов — одним запросом на весь список
        java.util.Map<UUID, java.util.Map<UUID, ChatWebDtos.ParticipantRestrictions>> restricted = restrictionsByChat(views);
        return views.stream().map(v -> withRestrictions(withWallpaper(toChatResponse(v, atts, commentCounts, reactionsByMessage, viewer, replies, profiles, pinned),
                walls.get(v.chat().getId()), hidden.contains(v.chat().getId())), restricted.get(v.chat().getId()))).toList();
    }

    private ChatWebDtos.ChatResponse toChatResponse(ChatService.ChatView view,
                                                    java.util.Map<UUID, List<AttachmentWebDtos.AttachmentResponse>> preloadedAtts,
                                                    java.util.Map<UUID, Long> preloadedCommentCounts,
                                                    java.util.Map<UUID, List<ru.spiritus.application.service.ReactionService.ReactionSummary>> preloadedReactions,
                                                    UUID viewer,
                                                    java.util.Map<UUID, MessageWebDtos.ReplyPreview> preloadedReplies,
                                                    java.util.Map<UUID, UserService.ProfileView> preloadedProfiles,
                                                    java.util.Map<UUID, MessageWebDtos.MessageResponse> preloadedPinned) {
        MessageWebDtos.MessageResponse last = null;
        Message lastMsg = view.lastMessage();
        if (lastMsg != null) {
            List<AttachmentWebDtos.AttachmentResponse> attachments = preloadedAtts.containsKey(lastMsg.getId())
                    ? preloadedAtts.getOrDefault(lastMsg.getId(), List.of())
                    : attachmentService.forMessage(lastMsg.getId()).stream().map(this::toAttachmentResponse).toList();
            long comments = preloadedCommentCounts.containsKey(lastMsg.getId())
                    ? preloadedCommentCounts.getOrDefault(lastMsg.getId(), 0L)
                    : messageService.countComments(lastMsg.getId());
            List<MessageWebDtos.ReactionResponse> reactions = preloadedReactions.containsKey(lastMsg.getId())
                    ? preloadedReactions.getOrDefault(lastMsg.getId(), List.of()).stream()
                        .map(r -> new MessageWebDtos.ReactionResponse(r.emoji(), r.count(), r.mine(), r.userIds())).toList()
                    : reactions(lastMsg);
            MessageService.ReadStats stats = viewer == null
                    ? new MessageService.ReadStats(false, 0, false)
                    : messageService.readStats(lastMsg, view.participants(), viewer);
            // Превью в списке чатов: бейдж непрочитанных комментариев не показываем, extra-запрос не делаем.
            last = toMessageResponse(lastMsg, attachments, comments, 0L, stats, reactions, preloadedReplies, null, preloadedProfiles, preloadedProfiles);
            if (view.chat().isSecret()) {
                last = withoutBody(last);
            }
        }
        MessageWebDtos.MessageResponse pinned = view.pinnedMessage() == null ? null
                : preloadedPinned.containsKey(view.pinnedMessage().getId()) ? preloadedPinned.get(view.pinnedMessage().getId())
                : toMessageResponse(view.pinnedMessage());
        if (pinned != null && view.chat().isSecret()) {
            pinned = withoutBody(pinned);
        }
        var mine = view.mine();
        return new ChatWebDtos.ChatResponse(
                view.chat().getId(), view.chat().getType(), view.chat().getTitle(),
                view.chat().getDescription(), chatAvatarUrl(view.chat()),
                view.chat().isAllowComments(),
                view.chat().getCreatedAt(), view.chat().getUpdatedAt(),
                view.participants().stream().map(p -> {
                    UserService.ProfileView pv = preloadedProfiles == null ? null : preloadedProfiles.get(p.getUserId());
                    return pv != null ? toParticipantResponse(p, pv) : toParticipantResponse(p);
                }).toList(),
                last,
                view.unreadCount(),
                view.mentionUnreadCount(),
                view.myRole() == null ? null : view.myRole().name(),
                view.myFolderId(),
                mine == null ? null : mine.getMutedUntil(),
                mine == null ? null : mine.getPinnedAt(),
                mine == null || mine.isNotifyPreview(),
                mine == null || mine.isNotifySound(),
                mine == null || mine.isNotifyVibrate(),
                pinned, null, false, view.chat().isForum());
    }

    /** #405: фон чата от администратора в ответе. */
    private java.util.Map<UUID, java.util.Map<UUID, ChatWebDtos.ParticipantRestrictions>> restrictionsByChat(List<ChatService.ChatView> views) {
        if (restrictionRepository == null) return java.util.Map.of();
        List<UUID> ids = views.stream().map(ChatService.ChatView::chat).filter(c -> c.isGroup() || c.isChannel())
                .map(ru.spiritus.domain.Chat::getId).toList();
        if (ids.isEmpty()) return java.util.Map.of();
        java.time.Instant now = java.time.Instant.now();
        java.util.Map<UUID, java.util.Map<UUID, ChatWebDtos.ParticipantRestrictions>> out = new java.util.HashMap<>();
        for (var r : restrictionRepository.findByChatIds(ids)) {
            if (!r.isActive(now)) continue;
            out.computeIfAbsent(r.chatId(), k -> new java.util.HashMap<>()).put(r.userId(),
                    new ChatWebDtos.ParticipantRestrictions(r.canSendMessages(), r.canSendMedia(), r.canSendPolls(),
                            r.canSendOther(), r.untilDate()));
        }
        return out;
    }

    private static ChatWebDtos.ChatResponse withRestrictions(ChatWebDtos.ChatResponse r,
                                                             java.util.Map<UUID, ChatWebDtos.ParticipantRestrictions> byUser) {
        if (byUser == null || byUser.isEmpty()) return r;
        List<ChatWebDtos.ParticipantResponse> participants = r.participants().stream().map(p -> {
            var rs = byUser.get(p.userId());
            return rs == null ? p : new ChatWebDtos.ParticipantResponse(p.userId(), p.username(), p.displayName(), p.avatarUrl(),
                    p.statusText(), p.online(), p.lastSeenAt(), p.lastReadAt(), p.role(), p.joinedAt(), p.updatedAt(),
                    p.realDisplayName(), p.nowPlaying(), p.kind(), p.isBot(), p.isSystem(), p.botDescription(), rs);
        }).toList();
        return new ChatWebDtos.ChatResponse(r.id(), r.type(), r.title(), r.description(), r.avatarUrl(), r.allowComments(),
                r.createdAt(), r.updatedAt(), participants, r.lastMessage(), r.unreadCount(), r.mentionUnreadCount(),
                r.role(), r.chatFolderId(), r.mutedUntil(), r.pinnedAt(), r.notifyPreview(), r.notifySound(), r.notifyVibrate(),
                r.pinnedMessage(), r.wallpaper(), r.wallpaperHidden(), r.forum());
    }

    private static ChatWebDtos.ChatResponse withWallpaper(ChatWebDtos.ChatResponse r, ru.spiritus.domain.ChatWallpaper w, boolean hidden) {
        if (w == null) return r;
        return new ChatWebDtos.ChatResponse(r.id(), r.type(), r.title(), r.description(), r.avatarUrl(), r.allowComments(),
                r.createdAt(), r.updatedAt(), r.participants(), r.lastMessage(), r.unreadCount(), r.mentionUnreadCount(),
                r.role(), r.chatFolderId(), r.mutedUntil(), r.pinnedAt(), r.notifyPreview(), r.notifySound(), r.notifyVibrate(),
                r.pinnedMessage(), w.spec(), hidden, r.forum());
    }
}
