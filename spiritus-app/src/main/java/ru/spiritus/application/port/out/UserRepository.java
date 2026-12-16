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
    boolean existsByUsername(String username);
    /** Пачкой по идентификаторам (#59: список поставивших реакцию — без N+1). */
    List<User> findAllById(Collection<UUID> ids);
    /** normalizedLowerPrefix уже приведён сервисом к нижнему регистру и очищен от '@'. */
    List<User> searchByPrefix(String normalizedLowerPrefix, UUID excludeUserId, int limit);

    // Папки чатов пользователя (arch_repo_user: подсчёт для лимита 10).
    ChatFolder saveFolder(ChatFolder folder);
    Optional<ChatFolder> findFolderById(UUID folderId);
    List<ChatFolder> findFoldersByUserId(UUID userId);
    long countFoldersByUserId(UUID userId);
    void deleteFolder(ChatFolder folder);
    long countChatsInFolder(UUID userId, UUID folderId);
    void clearFolderAssignments(UUID folderId);
}
