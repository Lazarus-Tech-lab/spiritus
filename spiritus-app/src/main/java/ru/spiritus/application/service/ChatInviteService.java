package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatInviteRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatInvite;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.InviteStatus;
import ru.spiritus.domain.ParticipantRole;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * #572: адресное приглашение в группу/канал — карточка в личке (MessageResponse.invite).
 * Принять или отклонить может только адресат; общая ссылка не создаётся.
 */
@Service
public class ChatInviteService {
    /** Внешний статус карточки. */
    public enum CardStatus { PENDING, ACCEPTED, DECLINED, EXPIRED }

    /** Данные карточки для маппера. */
    public record Card(ChatInvite invite, Chat chat, CardStatus status) {}

    private static final String CACHE = "inviteCardsCache";

    private final ChatInviteRepository invites;
    private final ChatRepository chatRepository;
    private final MessageRepository messageRepository;
    private final MessageEventPublisher eventPublisher;
    private final ChatService chatService;

    public ChatInviteService(ChatInviteRepository invites, ChatRepository chatRepository,
                             MessageRepository messageRepository, MessageEventPublisher eventPublisher,
                             ChatService chatService) {
        this.invites = invites;
        this.chatRepository = chatRepository;
        this.messageRepository = messageRepository;
        this.eventPublisher = eventPublisher;
        this.chatService = chatService;
    }

    public static CardStatus statusOf(ChatInvite invite, Instant now) {
        if (invite.getStatus() == InviteStatus.ACCEPTED) return CardStatus.ACCEPTED;
        if (invite.getStatus() == InviteStatus.REJECTED) return CardStatus.DECLINED;
        return invite.isExpired(now) ? CardStatus.EXPIRED : CardStatus.PENDING;
    }

    @Transactional
    public ChatService.ChatView accept(UUID currentUserId, UUID chatId) {
        ChatInvite invite = invites.findByChatIdAndUserId(chatId, currentUserId)
                .orElseThrow(() -> ApiException.notFound("invite"));
        // Уже участник (например, вступил по ссылке) — идемпотентно, ничего не меняем.
        if (chatRepository.findParticipant(chatId, currentUserId).isPresent()) {
            return chatService.getChat(currentUserId, chatId);
        }
        Instant now = Instant.now();
        chatService.requireNotBanned(chatId, currentUserId); // #748
        CardStatus status = statusOf(invite, now);
        if (status == CardStatus.DECLINED) throw ApiException.gone("invite is declined");
        if (status == CardStatus.EXPIRED) throw ApiException.gone("invite is expired");
        // ACCEPTED, но не участник (вышел/удалён) — повторно по старой карточке не пускаем.
        if (status == CardStatus.ACCEPTED) throw ApiException.gone("invite is already used");
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("invite"));
        ParticipantRole role = chat.isChannel() ? invite.getRole() : ParticipantRole.MEMBER;
        invite.accept();
        invites.save(invite);
        chatRepository.saveParticipant(ChatParticipant.create(chatId, currentUserId, role));
        chat.touch(now);
        chatRepository.saveChat(chat);
        eventPublisher.publishChatEvent(new ChatEvent(ChatEvent.CHAT_UPDATED, chatId, currentUserId, null, now));
        chatService.notifyJoined(chatId, currentUserId, role); // #748: chat_member / my_chat_member
        publishCardUpdated(invite, currentUserId);
        return chatService.getChat(currentUserId, chatId);
    }

    @Transactional
    public void decline(UUID currentUserId, UUID chatId) {
        ChatInvite invite = invites.findByChatIdAndUserId(chatId, currentUserId)
                .orElseThrow(() -> ApiException.notFound("invite"));
        if (invite.getStatus() == InviteStatus.ACCEPTED) throw ApiException.conflict("invite is already accepted");
        if (invite.getStatus() == InviteStatus.REJECTED) return; // повторное «Отклонить» — без изменений
        invite.reject();
        invites.save(invite);
        publishCardUpdated(invite, currentUserId);
    }

    /** Кэширует карточки набора сообщений в рамках HTTP-запроса (без N+1 в ленте). */
    @SuppressWarnings("unchecked")
    @Transactional(readOnly = true)
    public void prefetch(Collection<UUID> messageIds) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null || messageIds == null || messageIds.isEmpty()) return;
        Map<UUID, Card> cache = new HashMap<>(load(messageIds));
        for (UUID id : messageIds) cache.putIfAbsent(id, null); // «не приглашение» — тоже ответ
        Object prev = attrs.getAttribute(CACHE, RequestAttributes.SCOPE_REQUEST);
        if (prev instanceof Map<?, ?> m) ((Map<UUID, Card>) m).forEach(cache::putIfAbsent);
        attrs.setAttribute(CACHE, cache, RequestAttributes.SCOPE_REQUEST);
    }

    @SuppressWarnings("unchecked")
    @Transactional(readOnly = true)
    public Card findByMessage(UUID messageId) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            Object hit = attrs.getAttribute(CACHE, RequestAttributes.SCOPE_REQUEST);
            if (hit instanceof Map<?, ?> m && m.containsKey(messageId)) return ((Map<UUID, Card>) m).get(messageId);
        }
        return load(List.of(messageId)).get(messageId);
    }

    private Map<UUID, Card> load(Collection<UUID> messageIds) {
        List<ChatInvite> found = invites.findByMessageIds(messageIds);
        Map<UUID, Card> out = new HashMap<>();
        if (found.isEmpty()) return out;
        Instant now = Instant.now();
        Map<UUID, Chat> chats = new HashMap<>();
        for (ChatInvite i : found) {
            Chat chat = chats.computeIfAbsent(i.getChatId(), id -> chatRepository.findChatById(id).orElse(null));
            if (chat != null) out.put(i.getMessageId(), new Card(i, chat, statusOf(i, now)));
        }
        return out;
    }

    /** Обновить карточку у обоих участников лички. */
    private void publishCardUpdated(ChatInvite invite, UUID actor) {
        if (invite.getMessageId() == null) return;
        messageRepository.findById(invite.getMessageId()).ifPresent(m -> eventPublisher.publishChatEvent(
                new ChatEvent(ChatEvent.MESSAGE_UPDATED, m.getChatId(), actor, m.getId(), Instant.now())));
    }
}
