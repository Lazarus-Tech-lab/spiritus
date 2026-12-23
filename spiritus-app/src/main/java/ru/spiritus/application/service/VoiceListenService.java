package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.VoiceListenRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.AttachmentKind;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * #351: прослушано ли голосовое (кружок). listenedByMe — я прослушал (на всех моих устройствах), listened — прослушал
 * кто-то кроме отправителя (отправитель видит, что его послушали). Отметка рассылает message.updated.
 */
@Service
public class VoiceListenService {
    public record State(boolean listenedByMe, boolean listened) {}

    private final VoiceListenRepository listens;
    private final AttachmentRepository attachments;
    private final MessageRepository messages;
    private final ChatRepository chats;
    private final MessageEventPublisher events;

    public VoiceListenService(VoiceListenRepository listens, AttachmentRepository attachments, MessageRepository messages,
                              ChatRepository chats, MessageEventPublisher events) {
        this.listens = listens; this.attachments = attachments; this.messages = messages; this.chats = chats; this.events = events;
    }

    public static boolean tracked(Attachment a) {
        return a.getKind() == AttachmentKind.VOICE || a.getKind() == AttachmentKind.VIDEO_MESSAGE;
    }

    /** Отметить прослушивание — участником чата сообщения; своё не отмечается. */
    @Transactional
    public void mark(UUID userId, UUID attachmentId) {
        Attachment a = attachments.findById(attachmentId).orElseThrow(() -> ApiException.notFound("attachment"));
        if (!tracked(a) || a.getMessageId() == null) throw ApiException.validation("only voice messages and video notes can be listened");
        var m = messages.findById(a.getMessageId()).orElseThrow(() -> ApiException.notFound("message"));
        chats.findParticipant(m.getChatId(), userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (a.getUploaderId().equals(userId)) return;
        if (listens.mark(attachmentId, userId)) {
            cache().remove(attachmentId);
            events.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, m.getChatId(), userId, m.getId(), Instant.now()));
        }
    }

    /** Состояния для набора вложений (голосовые/кружки) — одним запросом; кэш на HTTP-запрос. */
    @Transactional(readOnly = true)
    public void prefetch(Collection<Attachment> list, UUID viewerId) {
        Map<UUID, State> cache = cache();
        List<Attachment> need = list.stream().filter(VoiceListenService::tracked).filter(a -> !cache.containsKey(a.getId())).toList();
        if (need.isEmpty()) return;
        Map<UUID, List<UUID>> byAtt = new HashMap<>();
        for (UUID[] r : listens.listeners(need.stream().map(Attachment::getId).toList())) byAtt.computeIfAbsent(r[0], k -> new java.util.ArrayList<>()).add(r[1]);
        for (Attachment a : need) {
            List<UUID> who = byAtt.getOrDefault(a.getId(), List.of());
            cache.put(a.getId(), new State(viewerId != null && who.contains(viewerId), who.stream().anyMatch(u -> !u.equals(a.getUploaderId()))));
        }
    }

    public State stateFor(Attachment a, UUID viewerId) {
        if (!tracked(a)) return null;
        prefetch(List.of(a), viewerId);
        return cache().get(a.getId());
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, State> cache() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) return new HashMap<>();
        Object c = attrs.getAttribute("voiceListenCache", RequestAttributes.SCOPE_REQUEST);
        if (c == null) { c = new HashMap<UUID, State>(); attrs.setAttribute("voiceListenCache", c, RequestAttributes.SCOPE_REQUEST); }
        return (Map<UUID, State>) c;
    }
}
