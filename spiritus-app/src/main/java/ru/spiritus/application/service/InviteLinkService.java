package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.InviteLinkRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.InviteLink;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** #30: ссылки-приглашения в группы и каналы — создание/отзыв владельцем, превью и вступление по токену. */
@Service
public class InviteLinkService {
    public record Preview(Chat chat, int participantsCount, boolean alreadyMember) {}

    private final ChatRepository chatRepository;
    private final InviteLinkRepository linkRepository;
    private final MessageEventPublisher eventPublisher;
    private final ChatService chatService;
    private final ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository;

    public InviteLinkService(ChatRepository chatRepository, InviteLinkRepository linkRepository,
                             MessageEventPublisher eventPublisher, ChatService chatService,
                             ru.spiritus.application.port.out.ChatInviteRepository chatInviteRepository) {
        this.chatInviteRepository = chatInviteRepository;
        this.chatRepository = chatRepository;
        this.linkRepository = linkRepository;
        this.eventPublisher = eventPublisher;
        this.chatService = chatService;
    }

    @Transactional
    public InviteLink create(UUID currentUserId, UUID chatId, Instant expiresAt, Integer usageLimit) {
        requireManageable(currentUserId, chatId);
        try {
            return linkRepository.save(InviteLink.create(chatId, currentUserId, expiresAt, usageLimit, Instant.now()));
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<InviteLink> list(UUID currentUserId, UUID chatId) {
        requireManageable(currentUserId, chatId);
        return linkRepository.findByChatId(chatId);
    }

    @Transactional
    public void revoke(UUID currentUserId, UUID chatId, UUID linkId) {
        requireManageable(currentUserId, chatId);
        InviteLink link = linkRepository.findByIdAndChatId(linkId, chatId)
                .orElseThrow(() -> ApiException.notFound("invite link"));
        linkRepository.revoke(link.getId(), Instant.now());
    }

    @Transactional(readOnly = true)
    public Preview preview(UUID currentUserId, String token) {
        InviteLink link = linkRepository.findByToken(token).orElseThrow(() -> ApiException.notFound("invite link"));
        boolean member = chatRepository.findParticipant(link.getChatId(), currentUserId).isPresent();
        // Участнику превью отдаём даже по недействительной ссылке (как и join) — чат просто открывается.
        if (!member) requireActive(token);
        Chat chat = chatRepository.findChatById(link.getChatId()).orElseThrow(() -> ApiException.notFound("invite link"));
        int count = chatRepository.findParticipants(chat.getId()).size();
        return new Preview(chat, count, member);
    }

    @Transactional
    public ChatService.ChatView join(UUID currentUserId, String token) {
        InviteLink link = linkRepository.findByToken(token).orElseThrow(() -> ApiException.notFound("invite link"));
        UUID chatId = link.getChatId();
        // Уже участник — идемпотентно, счётчик не растёт, даже если ссылка уже недействительна.
        if (chatRepository.findParticipant(chatId, currentUserId).isPresent()) {
            return chatService.getChat(currentUserId, chatId);
        }
        Instant now = Instant.now();
        chatService.requireNotBanned(chatId, currentUserId); // #748
        if (!link.isActive(now)) throw gone(link, now);
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("invite link"));
        requireJoinable(chat);
        if (!linkRepository.tryConsume(link.getId(), now)) {
            throw ApiException.gone("invite link is no longer valid");
        }
        ParticipantRole role = chat.isGroup() ? ParticipantRole.MEMBER : ParticipantRole.SUBSCRIBER;
        // #53: приглашённый получает роль из PENDING-приглашения (канал: ADMIN/SUBSCRIBER)
        var invite = chatInviteRepository.findByChatIdAndUserId(chatId, currentUserId)
                .filter(i -> i.getStatus().isPending());
        if (invite.isPresent() && chat.isChannel()) role = invite.get().getRole();
        invite.ifPresent(i -> { i.accept(); chatInviteRepository.save(i); });
        chatRepository.saveParticipant(ChatParticipant.create(chatId, currentUserId, role));
        chat.touch(now);
        chatRepository.saveChat(chat);
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.CHAT_UPDATED, chatId, currentUserId, null, Instant.now()));
        chatService.notifyJoined(chatId, currentUserId, role); // #748: chat_member / my_chat_member
        return chatService.getChat(currentUserId, chatId);
    }

    private InviteLink requireActive(String token) {
        InviteLink link = linkRepository.findByToken(token).orElseThrow(() -> ApiException.notFound("invite link"));
        Instant now = Instant.now();
        if (!link.isActive(now)) throw gone(link, now);
        return link;
    }

    private static ApiException gone(InviteLink link, Instant now) {
        String why = link.isRevoked() ? "revoked" : link.isExpired(now) ? "expired" : "exhausted";
        return ApiException.gone("invite link is " + why);
    }

    private void requireManageable(UUID currentUserId, UUID chatId) {
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        requireJoinable(chat);
        ChatParticipant p = chatRepository.findParticipant(chatId, currentUserId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (!p.isOwner()) throw ApiException.forbidden("only the chat owner can manage invite links");
    }

    private static void requireJoinable(Chat chat) {
        if (chat.isDirect() || chat.isSelf() || chat.isSecret()) {
            throw ApiException.validation("invite links are only for GROUP and CHANNEL chats");
        }
    }
}
