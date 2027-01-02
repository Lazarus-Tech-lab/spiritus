package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.ScheduledMessageRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.ScheduledMessage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * #26 (B13): отложенные сообщения. Создать/изменить/отменить/список — только автору. Планировщик раз в 30 с
 * берёт созданные записи (claim PENDING→SENDING условным UPDATE — защита от двух экземпляров) и отправляет
 * через {@link MessageService#sendMessage} от имени автора (clientNonce = "sched:&lt;id&gt;" — повтор не даёт дубля).
 * Каждая запись — в своей транзакции: ошибка одной (FAILED) не валит пачку. Только текст и ответ; SECRET запрещён.
 */
@Service
public class ScheduledMessageService {
    private static final Logger log = LoggerFactory.getLogger(ScheduledMessageService.class);
    static final int BATCH = 100;
    static final Duration MAX_AHEAD = Duration.ofDays(365);
    /** SENDING старше этого — процесс упал посреди отправки; повтор безопасен благодаря clientNonce. */
    static final Duration STALE_SENDING = Duration.ofMinutes(5);

    private final ScheduledMessageRepository repository;
    private final ChatRepository chatRepository;
    private final MessageService messageService;
    private final TransactionTemplate tx;

    public ScheduledMessageService(ScheduledMessageRepository repository, ChatRepository chatRepository,
                                   MessageService messageService, PlatformTransactionManager txManager) {
        this.repository = repository;
        this.chatRepository = chatRepository;
        this.messageService = messageService;
        this.tx = new TransactionTemplate(txManager);
        this.tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    private ChatTopicService chatTopics;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setChatTopics(ChatTopicService chatTopics) { this.chatTopics = chatTopics; }

    private ChatRestrictionPolicy restrictions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestrictions(ChatRestrictionPolicy restrictions) { this.restrictions = restrictions; }

    @Transactional
    public ScheduledMessage create(UUID userId, UUID chatId, String body, Instant sendAt, UUID replyToMessageId,
                                   UUID topicId) {
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        ChatParticipant participant = chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (chat.isChannel() && !participant.getRole().canWriteToChannel()) {
            throw ApiException.forbidden("subscribers cannot post to a channel");
        }
        if (restrictions != null) restrictions.require(chat, userId, ru.spiritus.domain.ChatRestriction.Kind.MESSAGE); // #752
        if (chat.isSecret()) throw ApiException.validation("scheduled messages are not available in secret chats");
        if (topicId != null) {
            if (chatTopics == null) throw ApiException.validation("chat is not a forum");
            chatTopics.resolveFeed(chat, topicId); // 400: не форум / чужая тема
        }
        Instant now = Instant.now();
        return repository.save(ScheduledMessage.create(chatId, userId, normalizeBody(body),
                replyToMessageId, topicId, requireSendAt(sendAt, now), now));
    }

    @Transactional(readOnly = true)
    public List<ScheduledMessage> list(UUID userId, UUID chatId) {
        return repository.findPending(userId, chatId);
    }

    @Transactional
    public ScheduledMessage update(UUID userId, UUID chatId, UUID id, String body, Instant sendAt) {
        ScheduledMessage m = requireOwn(userId, chatId, id);
        if (!m.isEditable()) throw ApiException.conflict("scheduled message is already " + m.getStatus());
        Instant now = Instant.now();
        // условный UPDATE: если планировщик успел взять запись между чтением и записью — 409, а не затирание SENT
        if (!repository.editIfPending(id, body == null ? null : normalizeBody(body),
                sendAt == null ? null : requireSendAt(sendAt, now), now)) {
            throw ApiException.conflict("scheduled message is no longer pending");
        }
        return repository.findById(id).orElseThrow(() -> ApiException.notFound("scheduled message"));
    }

    @Transactional
    public void cancel(UUID userId, UUID chatId, UUID id) {
        ScheduledMessage m = requireOwn(userId, chatId, id);
        if (!m.isEditable()) throw ApiException.conflict("scheduled message is already " + m.getStatus());
        if (!repository.cancelIfPending(id, Instant.now())) {
            throw ApiException.conflict("scheduled message is no longer pending");
        }
    }

    @Scheduled(fixedDelayString = "${spiritus.scheduled.check-ms:30000}",
            initialDelayString = "${spiritus.scheduled.initial-delay-ms:30000}")
    public void dispatchScheduled() {
        try {
            dispatchDue(Instant.now());
        } catch (RuntimeException e) {
            log.warn("scheduled messages dispatch failed", e);
        }
    }

    /** Отправить всё, что пора на момент now. Возвращает число отправленных. */
    public int dispatchDue(Instant now) {
        Instant staleBefore = now.minus(STALE_SENDING);
        int sent = 0;
        for (UUID id : repository.findDueIds(now, staleBefore, BATCH)) {
            try {
                Boolean claimed = tx.execute(s -> repository.claim(id, now, staleBefore));
                if (!Boolean.TRUE.equals(claimed)) continue;
                tx.executeWithoutResult(s -> send(id));
                sent++;
            } catch (RuntimeException e) {
                log.warn("scheduled message {} failed: {}", id, e.toString());
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                if (reason.length() > 250) reason = reason.substring(0, 250);
                final String error = reason;
                tx.executeWithoutResult(s -> repository.markFailed(id, error, Instant.now()));
            }
        }
        return sent;
    }

    private void send(UUID id) {
        ScheduledMessage m = repository.findById(id).orElseThrow(() -> ApiException.notFound("scheduled message"));
        Message message = messageService.sendMessage(m.getAuthorId(), m.getChatId(), m.getBody(), List.of(), null, null,
                null, m.getReplyToMessageId(), "sched:" + id, null, null, m.getTopicId());
        repository.markSent(id, message.getId(), Instant.now());
    }

    private ScheduledMessage requireOwn(UUID userId, UUID chatId, UUID id) {
        return repository.findById(id)
                .filter(m -> m.getAuthorId().equals(userId) && m.getChatId().equals(chatId))
                .orElseThrow(() -> ApiException.notFound("scheduled message"));
    }

    private static String normalizeBody(String body) {
        String b = body == null ? "" : body.trim();
        if (b.isEmpty() || b.length() > MessageService.MAX_BODY_LENGTH) {
            throw ApiException.validation("body must be 1.." + MessageService.MAX_BODY_LENGTH + " characters");
        }
        return b;
    }

    private static Instant requireSendAt(Instant sendAt, Instant now) {
        if (sendAt == null || !sendAt.isAfter(now)) throw ApiException.validation("sendAt must be in the future");
        if (sendAt.isAfter(now.plus(MAX_AHEAD))) throw ApiException.validation("sendAt must be within 365 days");
        return sendAt;
    }
}
