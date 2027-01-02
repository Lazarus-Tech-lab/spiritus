package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.domain.Chat;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.ChatType;
import ru.spiritus.infrastructure.persistence.JpaChatParticipantRepository;
import ru.spiritus.infrastructure.persistence.JpaChatRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.ChatParticipantJpaEntity;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Repository
public class ChatRepositoryAdapter implements ChatRepository {
    private final JpaChatRepository chats;
    private final JpaChatParticipantRepository participants;
    private final TgNumSequences tgNums;

    public ChatRepositoryAdapter(JpaChatRepository chats, JpaChatParticipantRepository participants, TgNumSequences tgNums) {
        this.tgNums = tgNums;
        this.chats = chats;
        this.participants = participants;
    }

    @Override @Transactional
    public Chat saveChat(Chat chat) {
        // #690: tg_num выдаётся один раз при первом insert
        Long num = chat.getTgNum();
        if (num == null) num = chats.findById(chat.getId()).map(ChatJpaEntity::getTgNum).orElseGet(tgNums::nextChatNum);
        return toDomain(chats.save(toEntity(chat).withTgNum(num)));
    }
    /** #575: отложенные «хвостовые» touch: chatId → самое позднее пропущенное время (коалесцирование). */
    private final java.util.concurrent.ConcurrentHashMap<UUID, Instant> pendingTouch = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ScheduledExecutorService touchTrailer =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "chat-touch-trailer");
                t.setDaemon(true);
                return t;
            });

    @jakarta.annotation.PreDestroy
    void stopTrailer() { touchTrailer.shutdownNow(); }

    @Override public void touchChatIfStale(UUID chatId, Instant at) {
        if (chats.touchIfStale(chatId, at, at.minusSeconds(5)) > 0) {
            return;
        }
        // Обновление пропущено (updated_at свежее 5 с): догоняем один раз спустя 5 с, чтобы порядок списка не «застрял».
        // атомарно: задачу ставит только тот, кто создал запись (remove в задаче тоже атомарен)
        boolean[] first = {false};
        pendingTouch.compute(chatId, (k, prev) -> {
            first[0] = prev == null;
            return prev == null || at.isAfter(prev) ? at : prev;
        });
        if (first[0]) {
            touchTrailer.schedule(() -> {
                Instant ts = pendingTouch.remove(chatId);
                if (ts != null) {
                    try {
                        chats.touchAtLeast(chatId, ts);
                    } catch (RuntimeException ignored) {
                        // best effort
                    }
                }
            }, 5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }
    @Override public Optional<Chat> findChatById(UUID chatId) {
        return chats.findById(chatId).map(ChatRepositoryAdapter::toDomain);
    }
    @Override public List<Chat> findChatsByUserId(UUID userId, Instant cursorUpdatedAt, UUID cursorId, int limit) {
        var pageable = PageRequest.of(0, Math.max(1, limit));
        var rows = cursorUpdatedAt == null
                ? chats.findChatsByUserId(userId, pageable)
                : chats.findChatsByUserIdAfterCursor(userId, cursorUpdatedAt, cursorId, pageable);
        return rows.stream().map(ChatRepositoryAdapter::toDomain).toList();
    }
    @Override public List<Chat> findAdministeredChannels(UUID userId) {
        return chats.findAdministeredChannels(userId).stream().map(ChatRepositoryAdapter::toDomain).toList();
    }
    @Override public Optional<UUID> findDirectChatIdByPair(UUID userA, UUID userB) {
        Set<UUID> aChats = participants.findByUserId(userA).stream()
                .map(ChatParticipantJpaEntity::getChatId).collect(Collectors.toSet());
        Set<UUID> bChats = participants.findByUserId(userB).stream()
                .map(ChatParticipantJpaEntity::getChatId).collect(Collectors.toSet());
        aChats.retainAll(bChats);
        if (aChats.isEmpty()) return Optional.empty();
        return chats.findAllById(aChats).stream()
                .filter(c -> c.getType() == ChatType.DIRECT)
                .min(Comparator.comparing(ChatJpaEntity::getCreatedAt))
                .map(ChatJpaEntity::getId);
    }
    @Override public Optional<UUID> findSelfChatIdByUserId(UUID userId) {
        return participants.findByUserId(userId).stream()
                .map(ChatParticipantJpaEntity::getChatId)
                .distinct()
                .flatMap(chatId -> chats.findById(chatId).filter(c -> c.getType() == ChatType.SELF).stream())
                .min(Comparator.comparing(ChatJpaEntity::getCreatedAt))
                .map(ChatJpaEntity::getId);
    }
    @Override public Optional<UUID> findSecretChatIdByPair(UUID userA, UUID userB) {
        Set<UUID> aChats = participants.findByUserId(userA).stream()
                .map(ChatParticipantJpaEntity::getChatId).collect(Collectors.toSet());
        Set<UUID> bChats = participants.findByUserId(userB).stream()
                .map(ChatParticipantJpaEntity::getChatId).collect(Collectors.toSet());
        aChats.retainAll(bChats);
        if (aChats.isEmpty()) return Optional.empty();
        return chats.findAllById(aChats).stream()
                .filter(c -> c.getType() == ChatType.SECRET)
                .min(Comparator.comparing(ChatJpaEntity::getCreatedAt))
                .map(ChatJpaEntity::getId);
    }
    @Override public List<Chat> findPinnedChatsByUserId(UUID userId) {
        List<UUID> chatIds = participants.findByUserIdAndPinnedAtIsNotNullOrderByPinnedAtDesc(userId).stream()
                .map(ru.spiritus.infrastructure.persistence.entity.ChatParticipantJpaEntity::getChatId).toList();
        if (chatIds.isEmpty()) return List.of();
        java.util.Map<UUID, ru.spiritus.infrastructure.persistence.entity.ChatJpaEntity> byId =
                chats.findAllById(chatIds).stream().collect(java.util.stream.Collectors.toMap(
                        ru.spiritus.infrastructure.persistence.entity.ChatJpaEntity::getId, c -> c));
        return chatIds.stream().map(byId::get).filter(java.util.Objects::nonNull)
                .map(ChatRepositoryAdapter::toDomain).toList();
    }
    @Override public List<ChatParticipant> findParticipants(UUID chatId) {
        return participants.findByChatId(chatId).stream().map(ChatRepositoryAdapter::toParticipantDomain).toList();
    }
    @Override public List<UUID> findAdminUserIds(UUID chatId) {
        return participants.findUserIdsByChatIdAndRoleIn(chatId, List.of(
                ru.spiritus.domain.ParticipantRole.OWNER, ru.spiritus.domain.ParticipantRole.ADMIN,
                ru.spiritus.domain.ParticipantRole.POSTER));
    }
    @Override public List<ChatParticipant> findParticipantsByChatIds(java.util.Collection<UUID> chatIds) {
        if (chatIds == null || chatIds.isEmpty()) return List.of();
        return participants.findByChatIdIn(chatIds).stream().map(ChatRepositoryAdapter::toParticipantDomain).toList();
    }
    @Override public Optional<ChatParticipant> findParticipant(UUID chatId, UUID userId) {
        return participants.findByChatIdAndUserId(chatId, userId).map(ChatRepositoryAdapter::toParticipantDomain);
    }
    @Override public long countPinnedChats(UUID userId) {
        return participants.countByUserIdAndPinnedAtIsNotNull(userId);
    }
    @Override public ChatParticipant saveParticipant(ChatParticipant participant) {
        return toParticipantDomain(participants.save(toParticipantEntity(participant)));
    }
    @Override @Transactional
    public void deleteParticipant(UUID chatId, UUID userId) {
        participants.deleteByChatIdAndUserId(chatId, userId);
    }
    @Override public void deleteChat(UUID chatId) {
        chats.deleteById(chatId);
    }

    static ChatJpaEntity toEntity(Chat c) {
        return new ChatJpaEntity(c.getId(), c.getType(), c.getTitle(), c.getDescription(), c.getAvatarStorageKey(),
                c.isAllowComments(), c.isForum(), c.getCreatedBy(), c.getCreatedAt(), c.getUpdatedAt());
    }
    static Chat toDomain(ChatJpaEntity e) {
        return new Chat(e.getId(), e.getType(), e.getTitle(), e.getDescription(), e.getAvatarStorageKey(),
                e.isAllowComments(), e.isForum(), e.getCreatedBy(), e.getCreatedAt(), e.getUpdatedAt())
                .withTgNum(e.getTgNum());
    }
    static ChatParticipantJpaEntity toParticipantEntity(ChatParticipant p) {
        return new ChatParticipantJpaEntity(p.getId(), p.getChatId(), p.getUserId(), p.getRole(), p.getChatFolderId(), p.getJoinedAt(), p.getLastReadAt(),
                p.getMutedUntil(), p.getPinnedAt(), p.isNotifyPreview(), p.isNotifySound(), p.isNotifyVibrate());
    }
    static ChatParticipant toParticipantDomain(ChatParticipantJpaEntity e) {
        return new ChatParticipant(e.getId(), e.getChatId(), e.getUserId(), e.getRole(), e.getChatFolderId(), e.getJoinedAt(), e.getLastReadAt(),
                e.getMutedUntil(), e.getPinnedAt(), e.isNotifyPreview(), e.isNotifySound(), e.isNotifyVibrate());
    }
}
