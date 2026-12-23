package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ChatWallpaperRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatWallpaper;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * #405: фон канала (и группы) от владельца или администратора — его видят все участники, пока у себя не отключат.
 * Порядок на клиенте: свой фон этого чата → фон чата (если не отключён) → свой общий фон.
 * Картинка фона — вложение администратора (не к сообщению); участникам её отдаёт AttachmentService (isWallpaperOfChatWith).
 * Изменение фона — chat.updated всем участникам; отключение — user.updated своим устройствам.
 */
@Service
public class ChatWallpaperService {
    private static final Pattern ATTACHMENT = Pattern.compile("\"attachmentId\"\\s*:\\s*\"([0-9a-fA-F-]{36})\"");

    private final ChatWallpaperRepository wallpapers;
    private final ChatRepository chatRepository;
    private final AttachmentRepository attachmentRepository;
    private final MessageEventPublisher eventPublisher;

    public ChatWallpaperService(ChatWallpaperRepository wallpapers, ChatRepository chatRepository,
                                AttachmentRepository attachmentRepository, MessageEventPublisher eventPublisher) {
        this.wallpapers = wallpapers;
        this.chatRepository = chatRepository;
        this.attachmentRepository = attachmentRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public ChatWallpaper set(UUID actorId, UUID chatId, String spec) {
        requireModerator(actorId, chatId);
        ChatBackgroundService.validate(spec);
        String s = spec.trim();
        UUID attachmentId = null;
        var m = ATTACHMENT.matcher(s);
        if (m.find()) {
            attachmentId = UUID.fromString(m.group(1));
            var att = attachmentRepository.findById(attachmentId).orElseThrow(() -> ApiException.notFound("attachment"));
            // картинка — своя загрузка или уже фон этого чата (повторное сохранение другим администратором)
            boolean current = wallpapers.find(chatId).map(w -> att.getId().equals(w.attachmentId())).orElse(false);
            if (!att.getUploaderId().equals(actorId) && !current) throw ApiException.forbidden("attachment belongs to another user");
        }
        ChatWallpaper saved = wallpapers.save(new ChatWallpaper(chatId, s, attachmentId, actorId, Instant.now()));
        publishChat(actorId, chatId);
        return saved;
    }

    @Transactional
    public void reset(UUID actorId, UUID chatId) {
        requireModerator(actorId, chatId);
        wallpapers.delete(chatId);
        publishChat(actorId, chatId);
    }

    /** Участник отключает/включает фон чата у себя. */
    @Transactional
    public void setHidden(UUID userId, UUID chatId, boolean hidden) {
        chatRepository.findParticipant(chatId, userId).orElseThrow(() -> ApiException.notFound("chat"));
        wallpapers.setHidden(chatId, userId, hidden);
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.USER_UPDATED, null, userId, null, Instant.now()));
    }

    private void requireModerator(UUID actorId, UUID chatId) {
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        ChatParticipant me = chatRepository.findParticipant(chatId, actorId).orElseThrow(() -> ApiException.notFound("chat"));
        if (!chat.isChannel() && !chat.isGroup()) throw ApiException.validation("chat background is supported only for channels and groups");
        if (!me.isOwner() && !me.isAdmin()) throw ApiException.forbidden("only the owner or an admin can change the chat background");
    }

    private void publishChat(UUID actorId, UUID chatId) {
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.CHAT_UPDATED, chatId, actorId, null, Instant.now()));
    }
}
