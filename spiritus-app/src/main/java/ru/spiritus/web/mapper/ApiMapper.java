package ru.spiritus.web.mapper;

import org.springframework.stereotype.Component;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.application.service.ChatService;
import ru.spiritus.application.service.MessageService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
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

    public String avatarUrl(User user) {
        return user.getAvatarStorageKey() == null ? null : "/api/public/avatars/" + user.getId();
    }

    public UserWebDtos.UserResponse toUserResponse(UserService.ProfileView view) {
        User user = view.user();
        return new UserWebDtos.UserResponse(
                user.getId(), user.getUsername(), user.getDisplayName(),
                avatarUrl(user), user.getStatusText(), view.online(),
                user.getLastSeenAt(), user.getUpdatedAt());
    }

    public UserWebDtos.UserResponse toUserResponse(User user, boolean online) {
        return toUserResponse(new UserService.ProfileView(user, online));
    }

    public AttachmentWebDtos.AttachmentResponse toAttachmentResponse(Attachment attachment) {
        return new AttachmentWebDtos.AttachmentResponse(
                attachment.getId(), attachment.getMessageId(), attachment.getUploaderId(), attachment.getKind().name(),
                attachment.getFileName(), attachment.getContentType(), attachment.getSizeBytes(), attachment.getDurationSec(),
                attachment.getStickerId(), attachment.getStickerPackId(), attachment.getProcessingStatus(),
                attachment.getProcessedContentType(), attachment.getProcessedSizeBytes(), attachment.getCreatedAt(),
                attachment.getWaveform());
    }

    public MessageWebDtos.MessageResponse toMessageResponse(Message message) {
        List<AttachmentWebDtos.AttachmentResponse> attachments = attachmentService.forMessage(message.getId())
                .stream().map(this::toAttachmentResponse).toList();
        return toMessageResponse(message, attachments);
    }

    public MessageWebDtos.MessageResponse toMessageResponse(Message message, List<AttachmentWebDtos.AttachmentResponse> attachments) {
        boolean deleted = message.isDeleted();
        // У удалённого сообщения скрываем не только текст, но и вложения/стикер.
        List<AttachmentWebDtos.AttachmentResponse> safeAttachments = attachments == null || deleted ? List.of() : attachments;
        var sticker = safeAttachments.stream()
                .filter(a -> "STICKER".equals(a.kind()))
                .findFirst().orElse(null);
        MessageService.ReadStats stats = readStats(message);
        return new MessageWebDtos.MessageResponse(
                message.getId(), message.getChatId(), message.getSenderId(),
                deleted ? null : message.getBody(),
                message.getParentMessageId(), message.getForwardedFromMessageId(),
                message.getForwardedFromUserId(), message.getForwardedFromNickname(),
                message.getCreatedAt(), message.getEditedAt(), message.getDeletedAt(),
                deleted, messageService.countComments(message.getId()),
                message.getNonce(), message.getExpiresAt(),
                sticker == null ? null : sticker.stickerId(),
                sticker == null ? null : sticker.stickerPackId(),
                stats.readByMe(), stats.readCount(), stats.isReadByAll(),
                safeAttachments,
                message.getReplyToMessageId(),
                deleted ? null : toReplyPreview(message),
                deleted ? List.of() : reactions(message));
    }

    private List<MessageWebDtos.ReactionResponse> reactions(Message message) {
        UUID viewer = currentUserId();
        return reactionService.summary(message.getId(), viewer).stream()
                .map(r -> new MessageWebDtos.ReactionResponse(r.emoji(), r.count(), r.mine()))
                .toList();
    }

    private UUID currentUserId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof ru.spiritus.infrastructure.security.AuthenticatedUser p
                ? p.userId() : null;
    }

    private MessageWebDtos.ReplyPreview toReplyPreview(Message message) {
        return messageService.findReplyTarget(message).map(target -> {
            boolean targetDeleted = target.isDeleted();
            String kind = targetDeleted ? null : attachmentService.forMessage(target.getId()).stream()
                    .map(a -> a.getKind() == null ? null : a.getKind().name())
                    .filter(java.util.Objects::nonNull)
                    .findFirst().orElse(null);
            String name;
            try {
                name = userService.getProfileView(target.getSenderId()).user().getDisplayName();
            } catch (RuntimeException e) {
                name = null;
            }
            return new MessageWebDtos.ReplyPreview(target.getId(), target.getSenderId(), name,
                    targetDeleted ? null : target.getBody(), targetDeleted ? null : target.getNonce(),
                    kind, targetDeleted);
        }).orElse(null);
    }

    public MessageWebDtos.MessageResponse toLastMessageResponse(Message message) {
        if (message == null) return null;
        List<AttachmentWebDtos.AttachmentResponse> attachments = attachmentService.forMessage(message.getId())
                .stream().map(this::toAttachmentResponse).toList();
        return toMessageResponse(message, attachments);
    }

    public ChatWebDtos.ParticipantResponse toParticipantResponse(ChatParticipant participant) {
        UserService.ProfileView view = userService.getProfileView(participant.getUserId());
        User user = view.user();
        return new ChatWebDtos.ParticipantResponse(
                participant.getUserId(), user.getUsername(), user.getDisplayName(),
                avatarUrl(user), user.getStatusText(), view.online(), user.getLastSeenAt(),
                participant.getLastReadAt(),
                participant.getRole().name(), participant.getJoinedAt(), user.getUpdatedAt());
    }

    public UserWebDtos.ChatFolderResponse toChatFolderResponse(UserService.ChatFolderView view) {
        var folder = view.folder();
        return new UserWebDtos.ChatFolderResponse(
                folder.getId(), folder.getUserId(), folder.getTitle(), folder.getColor(),
                folder.getSortOrder(), folder.getCreatedAt(), folder.getUpdatedAt(), view.chatCount());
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
                r.createdAt(), r.editedAt(), r.deletedAt(), r.deleted(), r.commentCount(),
                r.nonce(), r.expiresAt(), r.stickerId(), r.stickerPackId(),
                r.readByMe(), r.readCount(), r.isReadByAll(), r.attachments(),
                r.replyToMessageId(), r.replyTo() == null ? null : new MessageWebDtos.ReplyPreview(
                        r.replyTo().id(), r.replyTo().senderId(), r.replyTo().senderDisplayName(),
                        null, null, r.replyTo().kind(), r.replyTo().deleted()),
                r.reactions());
    }

    public StickerWebDtos.StickerPackResponse toStickerPackResponse(ru.spiritus.application.service.StickerPackService.PackView view) {
        var pack = view.pack();
        return new StickerWebDtos.StickerPackResponse(
                pack.getId(), pack.getOwnerId(), pack.getTitle(), pack.getDescription(),
                pack.getPreviewStickerId(), pack.isPublic(), pack.getCreatedAt(), pack.getUpdatedAt(),
                view.stickerCount(), view.installedByMe());
    }

    public StickerWebDtos.StickerResponse toStickerResponse(ru.spiritus.domain.Sticker sticker) {
        return new StickerWebDtos.StickerResponse(
                sticker.getId(), sticker.getPackId(), sticker.getContentType(), sticker.getSizeBytes(),
                sticker.getWidth(), sticker.getHeight(), sticker.getEmoji(), sticker.getSortOrder(), sticker.getCreatedAt());
    }

    public MessageWebDtos.ReaderInfoResponse toReaderInfoResponse(MessageService.ReaderInfo info) {
        var view = userService.getProfileView(info.userId());
        return new MessageWebDtos.ReaderInfoResponse(
                info.userId(), view.user().getUsername(), view.user().getDisplayName(),
                avatarUrl(view.user()), info.lastReadAt());
    }

    public ChatWebDtos.ChatResponse toChatResponse(ChatService.ChatView view) {
        return new ChatWebDtos.ChatResponse(
                view.chat().getId(), view.chat().getType(), view.chat().getTitle(), view.chat().isAllowComments(),
                view.chat().getCreatedAt(), view.chat().getUpdatedAt(),
                view.participants().stream().map(this::toParticipantResponse).toList(),
                view.chat().isSecret() && view.lastMessage() != null
                        ? withoutBody(toLastMessageResponse(view.lastMessage()))
                        : toLastMessageResponse(view.lastMessage()),
                view.unreadCount(),
                view.mentionUnreadCount(),
                view.myRole() == null ? null : view.myRole().name(),
                view.myFolderId());
    }
}
