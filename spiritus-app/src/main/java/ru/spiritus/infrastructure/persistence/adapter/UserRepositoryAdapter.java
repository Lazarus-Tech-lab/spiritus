package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.ChatFolder;
import ru.spiritus.domain.User;
import ru.spiritus.infrastructure.persistence.JpaChatFolderRepository;
import ru.spiritus.infrastructure.persistence.JpaChatParticipantRepository;
import ru.spiritus.infrastructure.persistence.JpaUserRepository;
import ru.spiritus.infrastructure.persistence.entity.ChatFolderJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.UserJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class UserRepositoryAdapter implements UserRepository {
    private final JpaUserRepository jpa;
    private final JpaChatFolderRepository folders;
    private final JpaChatParticipantRepository participants;
    private final TgNumSequences tgNums;

    public UserRepositoryAdapter(JpaUserRepository jpa, JpaChatFolderRepository folders,
                                 JpaChatParticipantRepository participants, TgNumSequences tgNums) {
        this.tgNums = tgNums;
        this.jpa = jpa;
        this.folders = folders;
        this.participants = participants;
    }

    @Override @Transactional
    public User save(User user) {
        // #690: tg_num выдаётся один раз при первом insert (у существующей строки колонка не обновляется)
        Long num = user.getTgNum();
        if (num == null) num = jpa.findById(user.getId()).map(UserJpaEntity::getTgNum).orElseGet(tgNums::nextUserNum);
        return toDomain(jpa.save(toEntity(user).withKindAndNum(user.getKind(), num)));
    }
    @Override public Optional<User> findById(UUID id) {
        return jpa.findById(id).map(UserRepositoryAdapter::toDomain);
    }
    @Override public Optional<User> findByUsername(String username) {
        return jpa.findByUsername(username).map(UserRepositoryAdapter::toDomain);
    }
    @Override public List<User> findByUsernamesIgnoreCase(java.util.Collection<String> usernames) {
        if (usernames == null || usernames.isEmpty()) return List.of();
        java.util.Set<String> lower = usernames.stream().map(u -> u.toLowerCase(java.util.Locale.ROOT)).collect(java.util.stream.Collectors.toSet());
        return jpa.findByLowerUsernameIn(lower).stream().map(UserRepositoryAdapter::toDomain).toList();
    }

    @Override public Optional<User> findByUsernameIgnoreCase(String username) {
        return jpa.findByUsernameIgnoreCase(username).map(UserRepositoryAdapter::toDomain);
    }
    @Override public void lockForUpdate(java.util.Collection<UUID> userIds) {
        userIds.stream().distinct().sorted().forEach(jpa::lockById); // по возрастанию id — без взаимных блокировок
    }
    @Override public boolean existsByUsername(String username) {
        return jpa.existsByUsername(username);
    }
    @Override public List<User> findAllById(java.util.Collection<UUID> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return jpa.findAllById(ids).stream().map(UserRepositoryAdapter::toDomain).toList();
    }
    @Override public long countHumans() { return jpa.countHumans(); }
    @Override public List<UUID> findHumanIdsAfter(UUID afterId, int limit) {
        UUID after = afterId == null ? new UUID(0L, 0L) : afterId;
        return jpa.findHumanIdsAfter(after, org.springframework.data.domain.PageRequest.of(0, limit));
    }
    @Override public List<User> searchByPrefix(String normalizedLowerPrefix, UUID excludeUserId, int limit) {
        String pattern = escapeLike(normalizedLowerPrefix) + "%";
        return jpa.searchByPrefix(pattern, excludeUserId, PageRequest.of(0, Math.max(1, limit)))
                .stream().map(UserRepositoryAdapter::toDomain).toList();
    }

    @Override public ChatFolder saveFolder(ChatFolder folder) {
        return toFolderDomain(folders.save(toFolderEntity(folder)));
    }
    @Override public Optional<ChatFolder> findFolderById(UUID folderId) {
        return folders.findById(folderId).map(UserRepositoryAdapter::toFolderDomain);
    }
    @Override public List<ChatFolder> findFoldersByUserId(UUID userId) {
        return folders.findByUserIdOrderBySortOrderAscCreatedAtAsc(userId).stream()
                .map(UserRepositoryAdapter::toFolderDomain).toList();
    }
    @Override public long countFoldersByUserId(UUID userId) {
        return folders.countByUserId(userId);
    }
    @Override public void deleteFolder(ChatFolder folder) {
        folders.deleteById(folder.getId());
    }
    @Override public java.util.Map<UUID, Long> countChatsByFolder(UUID userId, java.util.Collection<UUID> folderIds) {
        java.util.Map<UUID, Long> out = new java.util.HashMap<>();
        if (folderIds == null || folderIds.isEmpty()) return out;
        for (Object[] row : participants.countByUserIdGroupByFolder(userId, folderIds)) out.put((UUID) row[0], (Long) row[1]);
        return out;
    }

    @Override public long countChatsInFolder(UUID userId, UUID folderId) {
        return participants.countByUserIdAndChatFolderId(userId, folderId);
    }
    @Override @Transactional
    public void clearFolderAssignments(UUID folderId) {
        participants.clearFolderAssignments(folderId);
    }

    static String escapeLike(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\' || c == '%' || c == '_') sb.append('\\');
            sb.append(c);
        }
        return sb.toString();
    }

    static UserJpaEntity toEntity(User u) {
        return new UserJpaEntity(u.getId(), u.getUsername(), u.getDisplayName(), u.getPasswordHash(), u.getRole(),
                u.getAvatarStorageKey(), u.getStatusText(), u.getLastSeenAt(), u.getCreatedAt(), u.getUpdatedAt())
                .withPrivacy(u.getAvatarPrivacy(), u.getAvatarPrivacyExceptions(), u.getPublicAvatarStorageKey())
                .withCallsPrivacy(u.getCallsPrivacy())
                .withReleaseNotesOptout(u.isReleaseNotesOptout())
                .withKindAndNum(u.getKind(), u.getTgNum());
    }
    static User toDomain(UserJpaEntity e) {
        return new User(e.getId(), e.getUsername(), e.getDisplayName(), e.getPasswordHash(), e.getRole(),
                e.getAvatarStorageKey(), e.getStatusText(), e.getLastSeenAt(), e.getCreatedAt(), e.getUpdatedAt())
                .withPrivacy(e.getAvatarPrivacy(), e.getAvatarPrivacyExceptions(), e.getPublicAvatarStorageKey())
                .withCallsPrivacy(e.getCallsPrivacy())
                .withReleaseNotesOptout(e.isReleaseNotesOptout())
                .withKind(e.getKind()).withTgNum(e.getTgNum());
    }
    static ChatFolderJpaEntity toFolderEntity(ChatFolder f) {
        return new ChatFolderJpaEntity(f.getId(), f.getUserId(), f.getTitle(), f.getColor(), f.getSortOrder(), f.getCreatedAt(), f.getUpdatedAt());
    }
    static ChatFolder toFolderDomain(ChatFolderJpaEntity e) {
        return new ChatFolder(e.getId(), e.getUserId(), e.getTitle(), e.getColor(), e.getSortOrder(), e.getCreatedAt(), e.getUpdatedAt());
    }
}
