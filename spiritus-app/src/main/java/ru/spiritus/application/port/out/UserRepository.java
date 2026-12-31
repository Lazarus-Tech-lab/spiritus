package ru.spiritus.application.port.out;

import ru.spiritus.domain.ChatFolder;
import ru.spiritus.domain.User;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: UserRepository (архитектура arch_repo_user). Поиск по @nickname — префиксный, без учёта регистра. */
public interface UserRepository {
    User save(User user);
    Optional<User> findById(UUID id);
    Optional<User> findByUsername(String username);
    /** Поиск без учёта регистра (#25: разбор @ник обращается к сохранённому логину как есть). */
    Optional<User> findByUsernameIgnoreCase(String username);
    /** #313: пользователи по нескольким никам (без учёта регистра) — одним запросом. */
    default List<User> findByUsernamesIgnoreCase(java.util.Collection<String> usernames) {
        return usernames.stream().map(this::findByUsernameIgnoreCase).flatMap(Optional::stream).toList();
    }
    boolean existsByUsername(String username);
    /** #465: блокировка строк пользователей до конца транзакции (порядок — по возрастанию id). */
    default void lockForUpdate(Collection<UUID> userIds) {}
    /** Пачкой по идентификаторам (#59: список поставивших реакцию — без N+1). */
    List<User> findAllById(Collection<UUID> ids);
    /** #691: id людей (kind=USER) по возрастанию id, строго после {@code afterId} (null — с начала), не больше limit. */
    long countHumans();
    List<UUID> findHumanIdsAfter(UUID afterId, int limit);
    /** normalizedLowerPrefix уже приведён сервисом к нижнему регистру и очищен от '@'. */
    List<User> searchByPrefix(String normalizedLowerPrefix, UUID excludeUserId, int limit);

    // Папки чатов пользователя (arch_repo_user: подсчёт для лимита 10).
    ChatFolder saveFolder(ChatFolder folder);
    Optional<ChatFolder> findFolderById(UUID folderId);
    List<ChatFolder> findFoldersByUserId(UUID userId);
    long countFoldersByUserId(UUID userId);
    void deleteFolder(ChatFolder folder);
    long countChatsInFolder(UUID userId, UUID folderId);
    /** #313: число чатов в каждой папке пользователя — одним group by. */
    default java.util.Map<UUID, Long> countChatsByFolder(UUID userId, java.util.Collection<UUID> folderIds) {
        java.util.Map<UUID, Long> out = new java.util.HashMap<>();
        for (UUID f : folderIds) out.put(f, countChatsInFolder(userId, f));
        return out;
    }
    void clearFolderAssignments(UUID folderId);
}
