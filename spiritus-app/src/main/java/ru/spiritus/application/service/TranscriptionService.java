package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.TranscriberPort;
import ru.spiritus.domain.Attachment;
import ru.spiritus.application.port.out.VoiceTranscriptionRepository;

import java.io.InputStream;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * #371: расшифровка голосовых и кружков через OpenAI-совместимый сервис (адрес — TRANSCRIBE_API_URL; не задан —
 * функции нет). Запросы встают в очередь (один поток — сервис не перегружается). Одна расшифровка на вложение,
 * общая для участников; готово/сбой — message.updated. SECRET-чаты — нельзя (аудио зашифровано).
 */
@Service
public class TranscriptionService {
    private static final Logger log = LoggerFactory.getLogger(TranscriptionService.class);
    public static final String PENDING = "PENDING", DONE = "DONE", FAILED = "FAILED";

    public record State(String status, String text) {}

    private final TranscriberPort transcriber;
    private final VoiceTranscriptionRepository repo;
    private final AttachmentRepository attachments;
    private final MessageRepository messages;
    private final ChatRepository chats;
    private final FileStorage storage;
    private final MessageEventPublisher events;
    /** Очередь расшифровок: по одной. Поле не final — в тестах подменяется синхронным исполнителем. */
    ExecutorService queue = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "transcribe"); t.setDaemon(true); return t; });

    public TranscriptionService(TranscriberPort transcriber, VoiceTranscriptionRepository repo, AttachmentRepository attachments,
                                MessageRepository messages, ChatRepository chats, FileStorage storage, MessageEventPublisher events) {
        this.transcriber = transcriber; this.repo = repo; this.attachments = attachments; this.messages = messages;
        this.chats = chats; this.storage = storage; this.events = events;
    }

    public boolean enabled() { return transcriber.enabled(); }

    /** Поставить в очередь (уже готово или в очереди — без изменений; сбой — повтор). */
    @Transactional
    public State request(UUID userId, UUID attachmentId) {
        if (!enabled()) throw ApiException.validation("transcription is not configured on this server");
        Attachment a = attachments.findById(attachmentId).orElseThrow(() -> ApiException.notFound("attachment"));
        if (!VoiceListenService.tracked(a) || a.getMessageId() == null) throw ApiException.validation("only voice messages and video notes can be transcribed");
        var m = messages.findById(a.getMessageId()).orElseThrow(() -> ApiException.notFound("message"));
        var chat = chats.findChatById(m.getChatId()).orElseThrow(() -> ApiException.notFound("chat"));
        chats.findParticipant(m.getChatId(), userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (chat.isSecret()) throw ApiException.validation("secret chat audio is end-to-end encrypted");
        var existing = repo.find(attachmentId).orElse(null);
        if (existing != null && !FAILED.equals(existing.status())) return new State(existing.status(), existing.text());
        repo.save(new VoiceTranscriptionRepository.Row(attachmentId, PENDING, null, Instant.now()));
        UUID chatId = m.getChatId(), messageId = m.getId();
        String key = a.getProcessedStorageKey() != null ? a.getProcessedStorageKey() : a.getStorageKey();
        String type = a.getProcessedStorageKey() != null ? a.getProcessedContentType() : a.getContentType();
        String name = a.getFileName();
        Runnable job = () -> run(attachmentId, key, name, type, chatId, userId, messageId);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { queue.submit(job); }
            });
        } else queue.submit(job);
        events.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, userId, messageId, Instant.now()));
        return new State(PENDING, null);
    }

    private void run(UUID attachmentId, String key, String name, String type, UUID chatId, UUID actor, UUID messageId) {
        String status;
        String text = null;
        try (InputStream in = storage.get(key)) {
            text = transcriber.transcribe(in.readAllBytes(), name, type);
            status = DONE;
        } catch (Exception e) {
            log.warn("transcription failed for {}: {}", attachmentId, e.getMessage());
            status = FAILED;
        }
        repo.save(new VoiceTranscriptionRepository.Row(attachmentId, status, text, Instant.now()));
        events.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, actor, messageId, Instant.now()));
    }

    /** Состояния для набора вложений — одним запросом (кэш запроса). */
    @Transactional(readOnly = true)
    public void prefetch(Collection<Attachment> list) {
        Map<UUID, State> cache = cache();
        List<UUID> need = list.stream().filter(VoiceListenService::tracked).map(Attachment::getId).filter(id -> !cache.containsKey(id)).toList();
        if (need.isEmpty()) return;
        for (UUID id : need) cache.put(id, null);
        for (var e : repo.findAll(need)) cache.put(e.attachmentId(), new State(e.status(), e.text()));
    }

    public State stateFor(Attachment a) {
        if (!VoiceListenService.tracked(a)) return null;
        prefetch(List.of(a));
        return cache().get(a.getId());
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, State> cache() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) return new HashMap<>();
        Object c = attrs.getAttribute("transcriptionCache", RequestAttributes.SCOPE_REQUEST);
        if (c == null) { c = new HashMap<UUID, State>(); attrs.setAttribute("transcriptionCache", c, RequestAttributes.SCOPE_REQUEST); }
        return (Map<UUID, State>) c;
    }
}
