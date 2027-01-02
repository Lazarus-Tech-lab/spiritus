package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.PollRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.Poll;
import ru.spiritus.domain.PollOption;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * #327: опросы и списки задач. Опрос создаётся вместе с сообщением (текст сообщения = вопрос), голос и отметка
 * пункта рассылают message.updated — клиенты перечитывают сообщение. В SECRET-чатах опросов нет (текст шифруется).
 * Сводка для ленты — батчем на страницу ([forMessages]), кэш на HTTP-запрос.
 */
@Service
public class PollService {
    private final PollRepository polls;
    private final MessageService messageService;
    private final MessageRepository messageRepository;
    private final ChatRepository chatRepository;
    private final MessageEventPublisher events;

    public PollService(PollRepository polls, MessageService messageService, MessageRepository messageRepository,
                       ChatRepository chatRepository, MessageEventPublisher events) {
        this.polls = polls;
        this.messageService = messageService;
        this.messageRepository = messageRepository;
        this.chatRepository = chatRepository;
        this.events = events;
    }

    private ChatRestrictionPolicy restrictions;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setRestrictions(ChatRestrictionPolicy restrictions) { this.restrictions = restrictions; }

    /** Вариант для клиента: голоса, мой ли выбор, кто отметил пункт. */
    public record OptionView(UUID id, String text, long votes, boolean chosen, UUID doneBy, Instant doneAt) {}
    public record PollView(UUID id, String kind, String question, boolean multiple, boolean anonymous, boolean closed,
                           long voters, List<OptionView> options) {}

    @Transactional
    public Message create(UUID userId, UUID chatId, String kind, String question, List<String> options,
                          boolean multiple, boolean anonymous, String clientNonce) {
        return create(userId, chatId, kind, question, options, multiple, anonymous, clientNonce, null);
    }

    /** #749: то же, с ответом на сообщение (опрос от бота через Bot API sendPoll). */
    @Transactional
    public Message create(UUID userId, UUID chatId, String kind, String question, List<String> options,
                          boolean multiple, boolean anonymous, String clientNonce, UUID replyToMessageId) {
        return create(userId, chatId, kind, question, options, multiple, anonymous, clientNonce, replyToMessageId, null);
    }

    /** #750: то же, в тему форума (topicId). */
    @Transactional
    public Message create(UUID userId, UUID chatId, String kind, String question, List<String> options,
                          boolean multiple, boolean anonymous, String clientNonce, UUID replyToMessageId, UUID topicId) {
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        if (chat.isSecret()) throw ApiException.validation("polls are not available in secret chats");
        if (restrictions != null) restrictions.require(chat, userId, ru.spiritus.domain.ChatRestriction.Kind.POLLS); // #752
        String k = kind == null ? Poll.POLL : kind.trim().toUpperCase(java.util.Locale.ROOT);
        if (!Poll.POLL.equals(k) && !Poll.CHECKLIST.equals(k)) throw ApiException.validation("kind must be POLL or CHECKLIST");
        String q = question == null ? "" : question.strip();
        if (q.isEmpty() || q.length() > Poll.MAX_QUESTION) throw ApiException.validation("question must be 1.." + Poll.MAX_QUESTION + " characters");
        List<String> opts = new ArrayList<>();
        for (String o : options == null ? List.<String>of() : options) {
            String t = o == null ? "" : o.strip();
            if (t.isEmpty()) continue;
            if (t.length() > Poll.MAX_OPTION) throw ApiException.validation("option is too long");
            opts.add(t);
        }
        int min = Poll.CHECKLIST.equals(k) ? 1 : 2;
        if (opts.size() < min || opts.size() > Poll.MAX_OPTIONS) throw ApiException.validation("options: " + min + ".." + Poll.MAX_OPTIONS);
        if (Poll.POLL.equals(k) && new LinkedHashSet<>(opts).size() != opts.size()) throw ApiException.validation("options must be unique");
        Message message = messageService.sendMessage(userId, chatId, q, List.of(), null, null, null, replyToMessageId, clientNonce,
                null, null, topicId);
        if (polls.findByMessageId(message.getId()).isPresent()) return message; // повтор с тем же clientNonce
        Poll poll = polls.save(new Poll(UUID.randomUUID(), message.getId(), k, q, Poll.POLL.equals(k) && multiple,
                Poll.POLL.equals(k) && anonymous, false, Instant.now()));
        List<PollOption> list = new ArrayList<>();
        for (int i = 0; i < opts.size(); i++) list.add(new PollOption(UUID.randomUUID(), poll.id(), i, opts.get(i), null, null));
        polls.saveOptions(list);
        return message;
    }

    /** Голос: заменить мои голоса (пусто — отозвать). Один ответ — не больше одного варианта. */
    @Transactional
    public void vote(UUID userId, UUID chatId, UUID messageId, Collection<UUID> optionIds) {
        Poll poll = requirePoll(userId, chatId, messageId);
        if (poll.isChecklist()) throw ApiException.validation("checklist items are toggled, not voted");
        if (poll.closed()) throw ApiException.conflict("poll is closed");
        Set<UUID> chosen = new LinkedHashSet<>(optionIds == null ? List.of() : optionIds);
        if (!poll.multiple() && chosen.size() > 1) throw ApiException.validation("only one option can be chosen");
        Set<UUID> valid = polls.options(List.of(poll.id())).stream().map(PollOption::id).collect(Collectors.toSet());
        if (!valid.containsAll(chosen)) throw ApiException.notFound("option");
        polls.replaceVotes(poll.id(), userId, chosen);
        updated(chatId, userId, messageId);
    }

    /** Пункт списка: отметить/снять. Писать в чат нужно иметь право (в канале — авторы постов). */
    @Transactional
    public void toggle(UUID userId, UUID chatId, UUID messageId, UUID optionId) {
        Poll poll = requirePoll(userId, chatId, messageId);
        if (!poll.isChecklist()) throw ApiException.validation("only checklist items can be toggled");
        if (poll.closed()) throw ApiException.conflict("checklist is closed");
        Chat chat = chatRepository.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        ChatParticipant me = chatRepository.findParticipant(chatId, userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (chat.getType() == ru.spiritus.domain.ChatType.CHANNEL && !me.getRole().canWriteToChannel()) throw ApiException.forbidden("subscribers cannot edit the list");
        PollOption o = polls.options(List.of(poll.id())).stream().filter(x -> x.id().equals(optionId)).findFirst()
                .orElseThrow(() -> ApiException.notFound("option"));
        polls.saveOption(o.toggled(userId, Instant.now()));
        updated(chatId, userId, messageId);
    }

    /** Завершить опрос — только автор сообщения. */
    @Transactional
    public void close(UUID userId, UUID chatId, UUID messageId) {
        Poll poll = requirePoll(userId, chatId, messageId);
        Message m = messageRepository.findById(messageId).orElseThrow(() -> ApiException.notFound("message"));
        if (!m.getSenderId().equals(userId)) throw ApiException.forbidden("only the author can close the poll");
        if (!poll.closed()) polls.save(poll.close());
        updated(chatId, userId, messageId);
    }

    /** #749: stopPoll бота — закрыть опрос своего сообщения (чужой или не опрос — 400). */
    @Transactional
    public PollView closeByBot(UUID botId, UUID chatId, UUID messageId) {
        chatRepository.findParticipant(chatId, botId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        Message m = messageRepository.findById(messageId).filter(x -> x.getChatId().equals(chatId) && !x.isDeleted())
                .orElseThrow(() -> ApiException.notFound("message"));
        Poll poll = polls.findByMessageId(m.getId()).filter(p -> !p.isChecklist() && botId.equals(m.getSenderId()))
                .orElseThrow(() -> ApiException.validation("message can't be stopped"));
        if (!poll.closed()) polls.save(poll.close());
        updated(chatId, botId, messageId);
        return view(messageId);
    }

    /** #749: сводка опроса без зрителя (для бота chosen всегда false). */
    @Transactional(readOnly = true)
    public PollView view(UUID messageId) {
        forget(messageId);
        PollView v = forMessage(messageId, new UUID(0, 0));
        forget(messageId);
        return v;
    }

    /** Кто за что голосовал — только в открытых опросах. */
    @Transactional(readOnly = true)
    public Map<UUID, List<UUID>> voters(UUID userId, UUID chatId, UUID messageId) {
        Poll poll = requirePoll(userId, chatId, messageId);
        if (poll.anonymous()) throw ApiException.forbidden("poll is anonymous");
        Map<UUID, List<UUID>> out = new java.util.LinkedHashMap<>();
        for (UUID[] v : polls.votes(poll.id())) out.computeIfAbsent(v[0], k -> new ArrayList<>()).add(v[1]);
        return out;
    }

    private Poll requirePoll(UUID userId, UUID chatId, UUID messageId) {
        chatRepository.findParticipant(chatId, userId).orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        Message m = messageRepository.findById(messageId).filter(x -> x.getChatId().equals(chatId) && !x.isDeleted())
                .orElseThrow(() -> ApiException.notFound("message"));
        return polls.findByMessageId(m.getId()).orElseThrow(() -> ApiException.notFound("poll"));
    }

    private void updated(UUID chatId, UUID actor, UUID messageId) {
        events.publishChatEvent(new ChatEvent(ChatEvent.MESSAGE_UPDATED, chatId, actor, messageId, Instant.now()));
    }

    // ---------- сводка для ленты ----------

    /** Опросы сообщений страницы для зрителя — пятью запросами на страницу; кладутся в кэш запроса. */
    @Transactional(readOnly = true)
    public Map<UUID, PollView> forMessages(Collection<UUID> messageIds, UUID viewerId) {
        Map<UUID, PollView> cache = cache();
        List<UUID> missing = messageIds.stream().filter(id -> !cache.containsKey(id)).distinct().toList();
        if (!missing.isEmpty()) {
            List<Poll> list = polls.findByMessageIds(missing);
            for (UUID id : missing) cache.put(id, null);
            if (!list.isEmpty()) {
                List<UUID> pollIds = list.stream().map(Poll::id).toList();
                Map<UUID, List<PollOption>> opts = polls.options(pollIds).stream().collect(Collectors.groupingBy(PollOption::pollId));
                Map<UUID, Long> counts = polls.voteCounts(pollIds);
                Map<UUID, Long> voters = polls.voterCounts(pollIds);
                Set<UUID> mine = polls.myVotes(pollIds, viewerId);
                for (Poll p : list) {
                    List<OptionView> ov = opts.getOrDefault(p.id(), List.of()).stream()
                            .map(o -> new OptionView(o.id(), o.text(), counts.getOrDefault(o.id(), 0L), mine.contains(o.id()), o.doneBy(), o.doneAt()))
                            .toList();
                    cache.put(p.messageId(), new PollView(p.id(), p.kind(), p.question(), p.multiple(), p.anonymous(), p.closed(),
                            voters.getOrDefault(p.id(), 0L), ov));
                }
            }
        }
        Map<UUID, PollView> out = new HashMap<>();
        for (UUID id : messageIds) if (cache.get(id) != null) out.put(id, cache.get(id));
        return out;
    }

    public PollView forMessage(UUID messageId, UUID viewerId) { return forMessages(List.of(messageId), viewerId).get(messageId); }

    @SuppressWarnings("unchecked")
    private static Map<UUID, PollView> cache() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) return new HashMap<>();
        Object c = attrs.getAttribute("pollCache", RequestAttributes.SCOPE_REQUEST);
        if (c == null) { c = new HashMap<UUID, PollView>(); attrs.setAttribute("pollCache", c, RequestAttributes.SCOPE_REQUEST); }
        return (Map<UUID, PollView>) c;
    }

    /** Сброс кэша запроса после изменения (голос в том же запросе — ответ со свежими цифрами). */
    public static void forget(UUID messageId) { cache().remove(messageId); }
}
