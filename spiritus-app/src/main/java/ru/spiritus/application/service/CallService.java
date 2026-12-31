package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.CallEvent;
import ru.spiritus.application.port.out.CallEventPublisher;
import ru.spiritus.application.port.out.CallRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.UserBlockPolicy;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.Call;
import ru.spiritus.domain.CallEndReason;
import ru.spiritus.domain.CallState;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.Message;
import ru.spiritus.domain.User;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * #465: звонки 1:1 в DIRECT-чате. Сервер хранит состояние, проверяет приватность и ретранслирует SDP/ICE
 * (REST → RabbitMQ → SSE); медиа идёт напрямую по WebRTC.
 *
 * <p>Гонки: любой переход — условный UPDATE (WHERE status = текущий). Побочные эффекты (бабл в чате, события)
 * делает только тот вызов, чей UPDATE изменил строку; проигравший перечитывает звонок и возвращает текущее состояние
 * (идемпотентно) либо 409. «Занято» проверяется под блокировкой строк обоих пользователей.
 */
@Service
public class CallService {
    public static final Duration RING_TIMEOUT = Duration.ofSeconds(45);
    /** Страховка: ACTIVE дольше этого срока (оба клиента упали, hangup не пришёл) закрывается как FAILED. */
    public static final Duration MAX_ACTIVE = Duration.ofHours(4);
    public static final String ERR_NOT_DIRECT = "err_call_not_direct";
    public static final String ERR_PRIVACY = "err_call_privacy";
    public static final String ERR_STATE = "err_call_state";
    public static final String ERR_ANSWERED_ELSEWHERE = "err_call_answered_elsewhere";

    public static final String EVERYONE = "EVERYONE";
    public static final String CONTACTS = "CONTACTS";
    public static final String NOBODY = "NOBODY";

    public enum SignalKind { OFFER, ANSWER, ICE }

    public record Signal(SignalKind kind, String sdp, String candidate, String sdpMid, Integer sdpMLineIndex) {}
    public record Page(List<Call> items, String nextCursor) {}

    private final CallRepository calls;
    private final ChatRepository chats;
    private final UserRepository users;
    private final UserContactService contacts;
    private final UserBlockPolicy blocks;
    private final MessageService messages;
    private final CallEventPublisher events;

    public CallService(CallRepository calls, ChatRepository chats, UserRepository users, UserContactService contacts,
                       UserBlockPolicy blocks, MessageService messages, CallEventPublisher events) {
        this.calls = calls;
        this.chats = chats;
        this.users = users;
        this.contacts = contacts;
        this.blocks = blocks;
        this.messages = messages;
        this.events = events;
    }

    // ---------- приватность ----------

    @Transactional(readOnly = true)
    public String privacyMode(UUID userId) {
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        return normalize(u.getCallsPrivacy());
    }

    @Transactional
    public String setPrivacyMode(UUID userId, String mode) {
        String m = mode == null ? "" : mode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!EVERYONE.equals(m) && !CONTACTS.equals(m) && !NOBODY.equals(m)) {
            throw ApiException.validation("mode must be EVERYONE, CONTACTS or NOBODY");
        }
        User u = users.findById(userId).orElseThrow(() -> ApiException.notFound("user"));
        users.save(u.withCallsPrivacy(m));
        return m;
    }

    static String normalize(String stored) { return stored == null || stored.isBlank() ? CONTACTS : stored; }

    private void requireMayCall(UUID callerId, User callee) {
        String mode = normalize(callee.getCallsPrivacy());
        boolean allowed = switch (mode) {
            case EVERYONE -> true;
            case NOBODY -> false;
            default -> contacts.isContact(callee.getId(), callerId);
        };
        // Причина (приватность или блокировка) звонящему не раскрывается.
        if (!allowed || blocks.isBlocked(callerId, callee.getId())) {
            throw ApiException.coded(403, ERR_PRIVACY, "calls are not allowed by the recipient's settings");
        }
    }

    // ---------- переходы ----------

    @Transactional
    public Call start(UUID callerId, UUID callerSessionId, UUID chatId, boolean video) {
        Chat chat = chats.findChatById(chatId).orElseThrow(() -> ApiException.notFound("chat"));
        chats.findParticipant(chatId, callerId).orElseThrow(() -> ApiException.notFound("chat"));
        if (!chat.isDirect()) throw ApiException.coded(400, ERR_NOT_DIRECT, "calls are only available in direct chats");
        UUID calleeId = chats.findParticipants(chatId).stream().map(ChatParticipant::getUserId)
                .filter(id -> !id.equals(callerId)).findFirst().orElseThrow(() -> ApiException.notFound("chat"));
        User callee = users.findById(calleeId).orElseThrow(() -> ApiException.notFound("user"));
        // #690: ботам и системным аккаунтам звонить нельзя
        if (!callee.isHuman()) throw ApiException.forbidden("calls to bots and system accounts are not allowed");
        requireMayCall(callerId, callee);

        users.lockForUpdate(List.of(callerId, calleeId));
        Instant now = Instant.now();
        // Двойной тап/ретрай: мой уже звонящий звонок в этот же чат — вернуть его (идемпотентно, без BUSY и бабла).
        var mine = calls.findActiveFor(callerId);
        if (mine.isPresent() && mine.get().getState() == CallState.RINGING
                && mine.get().getCallerId().equals(callerId) && mine.get().getChatId().equals(chatId)) {
            return mine.get();
        }
        boolean busy = mine.isPresent() || calls.findActiveFor(calleeId).isPresent();
        if (busy) {
            Call c = calls.save(Call.busy(chatId, callerId, calleeId, callerSessionId, video, now));
            return finish(c.getId(), callerId, List.of(new CallEvent.Target(callerId, null))); // callee о звонке не узнаёт — только бабл «пропущенный»
        }
        Call c = calls.save(Call.ringing(chatId, callerId, calleeId, callerSessionId, video, now));
        events.publish(event(CallEvent.INCOMING, c, callerId, null, null)
                .withTargets(List.of(new CallEvent.Target(calleeId, null))));
        return c;
    }

    @Transactional
    public Call accept(UUID userId, UUID sessionId, UUID callId) {
        Call c = require(callId, userId);
        if (!c.getCalleeId().equals(userId)) throw ApiException.forbidden("only the callee can accept");
        Instant now = Instant.now();
        if (calls.accept(callId, sessionId, now)) {
            Call a = calls.findById(callId).orElseThrow();
            // acceptedSessionId нужен только устройствам получателя; звонящему — событие без него.
            events.publish(event(CallEvent.ACCEPTED, a, userId, sessionId, null)
                    .withTargets(List.of(new CallEvent.Target(a.getCalleeId(), null))));
            events.publish(event(CallEvent.ACCEPTED, a, userId, null, null)
                    .withTargets(List.of(new CallEvent.Target(a.getCallerId(), null))));
            return a;
        }
        Call cur = calls.findById(callId).orElseThrow();
        if (cur.getState() == CallState.ACTIVE) {
            if (sessionId != null && sessionId.equals(cur.getCalleeSessionId())) return cur; // повтор с того же устройства
            throw ApiException.coded(409, ERR_ANSWERED_ELSEWHERE, "call was answered on another device");
        }
        throw ApiException.coded(409, ERR_STATE, "call is already finished");
    }

    @Transactional
    public Call decline(UUID userId, UUID callId) {
        Call c = require(callId, userId);
        if (!c.getCalleeId().equals(userId)) throw ApiException.forbidden("only the callee can decline");
        if (c.isEnded()) return c;
        if (calls.end(callId, CallState.RINGING, CallEndReason.DECLINED, Instant.now())) return finish(callId, userId, null);
        Call cur = calls.findById(callId).orElseThrow();
        if (cur.isEnded()) return cur;
        throw ApiException.coded(409, ERR_STATE, "call is already answered");
    }

    /** Завершение любым участником: RINGING → CANCELLED (звонящий) / DECLINED (получатель), ACTIVE → COMPLETED; failed → FAILED. Идемпотентно. */
    @Transactional
    public Call hangup(UUID userId, UUID callId, boolean failed) {
        for (int attempt = 0; attempt < 3; attempt++) {
            Call c = require(callId, userId);
            if (c.isEnded()) return c;
            CallEndReason reason = failed ? CallEndReason.FAILED
                    : c.getState() == CallState.RINGING
                        ? (c.getCallerId().equals(userId) ? CallEndReason.CANCELLED : CallEndReason.DECLINED)
                        : CallEndReason.COMPLETED;
            if (calls.end(callId, c.getState(), reason, Instant.now())) return finish(callId, userId, null);
            // проиграли гонку (ответили/завершили одновременно) — смотрим новое состояние
        }
        return calls.findById(callId).orElseThrow();
    }

    /** Фоновая задача: закрыть звонок по таймауту; false — уже изменён другим переходом. */
    @Transactional
    public boolean expire(UUID callId, CallState from, CallEndReason reason, Instant now) {
        if (!calls.end(callId, from, reason, now)) return false;
        Call c = calls.findById(callId).orElseThrow();
        finish(callId, c.getCallerId(), null);
        return true;
    }

    @Transactional
    public void signal(UUID userId, UUID sessionId, UUID callId, Signal s) {
        Call c = require(callId, userId);
        if (c.getState() != CallState.ACTIVE) throw ApiException.coded(409, ERR_STATE, "call is not active");
        boolean fromCaller = c.getCallerId().equals(userId);
        if (s.kind() == SignalKind.OFFER && !fromCaller) throw ApiException.forbidden("only the caller sends an offer");
        if (s.kind() == SignalKind.ANSWER && fromCaller) throw ApiException.forbidden("only the callee sends an answer");
        UUID ownSession = fromCaller ? c.getCallerSessionId() : c.getCalleeSessionId();
        if (ownSession == null || !ownSession.equals(sessionId)) {
            throw ApiException.forbidden("this device does not participate in the call");
        }
        UUID peerSession = fromCaller ? c.getCalleeSessionId() : c.getCallerSessionId();
        events.publish(new CallEvent(CallEvent.SIGNAL, c.getId(), c.getChatId(), userId, userId, c.getState().name(), null,
                c.isVideo(), null, s.kind().name(), s.sdp(), s.candidate(), s.sdpMid(), s.sdpMLineIndex(), Instant.now(),
                List.of(new CallEvent.Target(c.peerOf(userId), peerSession))));
    }

    /** «Камера включалась» — влияет на вид бабла (видеозвонок). */
    @Transactional
    public void markVideo(UUID userId, UUID callId) {
        Call c = require(callId, userId);
        if (c.isEnded()) throw ApiException.coded(409, ERR_STATE, "call is already finished");
        calls.markVideoUsed(callId);
    }

    // ---------- чтение ----------

    @Transactional(readOnly = true)
    public Call get(UUID userId, UUID callId) { return require(callId, userId); }

    @Transactional(readOnly = true)
    public java.util.Optional<Call> active(UUID userId) { return calls.findActiveFor(userId); }

    @Transactional(readOnly = true)
    public Page history(UUID userId, String cursor, int limit) {
        int lim = Math.max(1, Math.min(limit, 100));
        Instant at = null;
        UUID id = null;
        if (cursor != null && !cursor.isBlank()) {
            try {
                String[] p = cursor.split("\\|");
                at = Instant.parse(p[0]);
                id = UUID.fromString(p[1]);
            } catch (RuntimeException e) {
                throw ApiException.validation("invalid cursor");
            }
        }
        List<Call> rows = calls.findHistory(userId, at, id, lim + 1);
        boolean more = rows.size() > lim;
        List<Call> items = more ? rows.subList(0, lim) : rows;
        Call last = items.isEmpty() ? null : items.get(items.size() - 1);
        return new Page(items, more ? last.getCreatedAt() + "|" + last.getId() : null);
    }

    // ---------- баблы ----------

    private static final String CACHE = "callBubblesCache";

    /** Кэширует баблы звонков набора сообщений в рамках HTTP-запроса (без N+1 в ленте). */
    @SuppressWarnings("unchecked")
    public void prefetch(java.util.Collection<UUID> messageIds) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null || messageIds == null || messageIds.isEmpty()) return;
        Map<UUID, Call> found = calls.findByMessageIds(messageIds);
        Map<UUID, Call> cache = new HashMap<>(found);
        for (UUID id : messageIds) cache.putIfAbsent(id, null); // «не звонок» — тоже ответ
        Object prev = attrs.getAttribute(CACHE, RequestAttributes.SCOPE_REQUEST);
        if (prev instanceof Map<?, ?> m) cache.putAll((Map<UUID, Call>) m);
        attrs.setAttribute(CACHE, cache, RequestAttributes.SCOPE_REQUEST);
    }

    @SuppressWarnings("unchecked")
    @Transactional(readOnly = true)
    public Call findByMessage(UUID messageId) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            Object hit = attrs.getAttribute(CACHE, RequestAttributes.SCOPE_REQUEST);
            if (hit instanceof Map<?, ?> m && m.containsKey(messageId)) return ((Map<UUID, Call>) m).get(messageId);
        }
        return calls.findByMessageIds(List.of(messageId)).get(messageId);
    }

    /** Запасной текст бабла (клиенты без поддержки звонков показывают его как обычное сообщение). */
    public static String bubbleText(Call c) {
        boolean video = c.isVideo() || c.isVideoUsed();
        CallEndReason r = c.getReason();
        if (r == CallEndReason.COMPLETED || (r == CallEndReason.FAILED && c.getAnsweredAt() != null)) {
            return (video ? "📹 Видеозвонок · " : "📞 Звонок · ") + formatDuration(c.durationSec());
        }
        return switch (r == null ? CallEndReason.FAILED : r) {
            case MISSED, BUSY -> "📞 Пропущенный звонок";
            case DECLINED -> "📞 Звонок отклонён";
            case CANCELLED -> "📞 Звонок отменён";
            default -> "📞 Звонок не удался";
        };
    }

    static String formatDuration(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, s) : String.format("%d:%02d", m, s);
    }

    // ---------- внутреннее ----------

    private Call require(UUID callId, UUID userId) {
        Call c = calls.findById(callId).orElseThrow(() -> ApiException.notFound("call"));
        if (!c.isParticipant(userId)) throw ApiException.notFound("call");
        return c;
    }

    /** Побочные эффекты победителя перехода в ENDED: бабл от инициатора и call.ended адресатам (по умолчанию — обоим). */
    private Call finish(UUID callId, UUID actorId, List<CallEvent.Target> targets) {
        Call c = calls.findById(callId).orElseThrow();
        Message m = messages.createCallMessage(c.getCallerId(), c.getChatId(), bubbleText(c));
        calls.attachMessage(callId, m.getId());
        Call done = calls.findById(callId).orElseThrow();
        List<CallEvent.Target> to = targets != null ? targets
                : List.of(new CallEvent.Target(done.getCallerId(), null), new CallEvent.Target(done.getCalleeId(), null));
        events.publish(event(CallEvent.ENDED, done, actorId, null, null).withTargets(to));
        return done;
    }

    private static Draft event(String type, Call c, UUID actorId, UUID acceptedSessionId, String kind) {
        return new Draft(new CallEvent(type, c.getId(), c.getChatId(), actorId, actorId, c.getState().name(),
                c.getReason() == null ? null : c.getReason().name(), c.isVideo(), acceptedSessionId, kind,
                null, null, null, null, Instant.now(), List.of()));
    }

    /** Заготовка события: адресатов добавляем отдельным вызовом, чтобы не плодить длинные конструкторы. */
    private record Draft(CallEvent e) {
        CallEvent withTargets(List<CallEvent.Target> t) {
            return new CallEvent(e.type(), e.callId(), e.chatId(), e.actorId(), e.fromUserId(), e.state(), e.reason(),
                    e.video(), e.acceptedSessionId(), e.kind(), e.sdp(), e.candidate(), e.sdpMid(), e.sdpMLineIndex(), e.at(), t);
        }
    }
}
