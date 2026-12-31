package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.PresencePort;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.application.port.out.UserPhotoRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.ChatFolder;
import ru.spiritus.domain.ChatParticipant;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserPhoto;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** UserService: профиль (displayName, statusText, аватарка), поиск по @nickname, presence. */
@Service
public class UserService {
    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    /** Профиль, обогащённый вычисляемым online (Redis presence EXISTS). */
    public record ProfileView(User user, boolean online, String nowPlaying, String botDescription) {
        /** #690: у BOT/SYSTEM нет присутствия и «слушаю». #710: описание — только у бота, пустое — null. */
        public ProfileView {
            if (user != null && !user.isHuman()) { online = false; nowPlaying = null; }
            if (user == null || !user.isBot() || botDescription == null || botDescription.isBlank()) botDescription = null;
        }
        public ProfileView(User user, boolean online, String nowPlaying) { this(user, online, nowPlaying, null); }
        public ProfileView(User user, boolean online) { this(user, online, null, null); }
    }
    public record PublicAvatar(InputStream input, String contentType) {}
    public record ChatFolderView(ChatFolder folder, long chatCount) {}

    static final long MAX_AVATAR_BYTES = 10L * 1024 * 1024;
    static final Map<String, String> AVATAR_TYPES = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/gif", "gif",
            "image/webp", "webp");

    private final UserRepository userRepository;
    private final PresencePort presencePort;
    private final FileStorage fileStorage;
    private final SystemSettingRepository settingsRepository;
    private final ChatRepository chatRepository;
    private final MessageEventPublisher eventPublisher;
    private final UserPhotoRepository photoRepository;

    public UserService(UserRepository userRepository, PresencePort presencePort, FileStorage fileStorage,
                       SystemSettingRepository settingsRepository, ChatRepository chatRepository,
                       MessageEventPublisher eventPublisher, UserPhotoRepository photoRepository) {
        this.photoRepository = photoRepository;
        this.userRepository = userRepository;
        this.presencePort = presencePort;
        this.fileStorage = fileStorage;
        this.settingsRepository = settingsRepository;
        this.chatRepository = chatRepository;
        this.eventPublisher = eventPublisher;
    }

    private ru.spiritus.application.port.out.BotRepository botRepository;

    /** #710: описание ботов для карточки «Начать» (необязательная зависимость, чтобы не ломать конструктор). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setBotRepository(ru.spiritus.application.port.out.BotRepository botRepository) { this.botRepository = botRepository; }

    @Transactional(readOnly = true)
    public User getProfile(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("user"));
    }

    /** #204: профили пачкой (один запрос в БД + один MGET presence). Отсутствующие пропускаются. */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, ProfileView> getProfileViews(java.util.Collection<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) return java.util.Map.of();
        java.util.List<User> users = userRepository.findAllById(new java.util.HashSet<>(userIds));
        java.util.Set<UUID> online = presencePort.onlineAmong(users.stream().map(User::getId).toList());
        java.util.Map<UUID, ProfileView> result = new java.util.HashMap<>();
        var music = presencePort.musicAmong(users.stream().map(User::getId).toList());
        // #710: описания ботов — одним IN-запросом, и только если боты есть
        var botIds = users.stream().filter(User::isBot).map(User::getId).toList();
        Map<UUID, String> descriptions = botRepository == null || botIds.isEmpty() ? Map.of() : botRepository.findDescriptions(botIds);
        for (User u : users) result.put(u.getId(), new ProfileView(u, online.contains(u.getId()), music.get(u.getId()), descriptions.get(u.getId())));
        return result;
    }

    @Transactional(readOnly = true)
    public ProfileView getProfileView(UUID userId) {
        User user = getProfile(userId);
        String description = user.isBot() && botRepository != null
                ? botRepository.findByUserId(userId).map(ru.spiritus.domain.Bot::getDescription).orElse(null) : null;
        return new ProfileView(user, presencePort.isOnline(userId), presencePort.musicAmong(java.util.List.of(userId)).get(userId), description);
    }

    /** displayName и statusText: trim; статус после чистки до 255; HTML и управляющие символы — 400; пустая строка очищает статус. */
    @Transactional
    public User updateProfile(UUID userId, String displayName, String statusText) {
        User user = getProfile(userId);
        boolean changed = false;
        if (displayName != null) {
            if (displayName.isBlank()) {
                throw ApiException.validation("displayName must not be blank");
            }
            user.rename(displayName);
            changed = true;
        }
        if (statusText != null) {
            String cleaned = cleanStatus(statusText);
            user.setStatusText(cleaned);
            changed = true;
        }
        if (changed) {
            user = userRepository.save(user);
            publishUserUpdated(userId);
        }
        touchPresence(userId);
        return user;
    }

    /**
     * Только JPEG/PNG/GIF/WebP, не больше MIN(лимит платформы, 10 МБ) (413). Ключ avatars/{uuid}.{ext}.
     * #331: прошлая аватарка не удаляется — остаётся в истории (user_photos, id = uuid ключа).
     */
    @Transactional
    public User setAvatar(UUID userId, String contentType, long sizeBytes, InputStream input) {
        User user = getProfile(userId);
        String newKey = storePhoto(userId, UserPhoto.MAIN, contentType, sizeBytes, input);
        user.setAvatarStorageKey(newKey);
        User saved = userRepository.save(user);
        publishUserUpdated(userId);
        return saved;
    }

    /** #331: проверить и сохранить файл фото, добавить запись в user_photos; вернуть ключ. */
    String storePhoto(UUID userId, String kind, String contentType, long sizeBytes, InputStream input) {
        String newKey = storeFile(contentType, sizeBytes, input);
        photoRepository.save(new UserPhoto(UserPhoto.idFromKey(newKey), userId, kind, newKey, Instant.now()));
        return newKey;
    }

    /** #333: проверить и сохранить файл изображения (avatars/{uuid}.{ext}) без записи в историю. */
    String storeFile(String contentType, long sizeBytes, InputStream input) {
        int limitMb = settingsRepository.findByKey(SystemSetting.PLATFORM_KEY)
                .map(SystemSetting::getMaxUploadSizeMb)
                .orElse(SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB);
        long limitBytes = Math.min(limitMb * 1024L * 1024L, MAX_AVATAR_BYTES);
        if (sizeBytes > limitBytes) {
            throw ApiException.payloadTooLarge("avatar exceeds max upload size of " + (limitBytes / (1024 * 1024)) + "MB");
        }
        String normalizedType = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT).trim();
        String extension = AVATAR_TYPES.get(normalizedType);
        if (extension == null) {
            throw ApiException.validation("avatar must be JPEG, PNG, GIF or WebP");
        }
        String newKey = "avatars/" + UUID.randomUUID() + "." + extension;
        fileStorage.put(newKey, input, sizeBytes);
        return newKey;
    }

    /** Удалить текущую аватарку: #331 — из истории тоже, основной становится предыдущая. */
    @Transactional
    public User deleteAvatar(UUID userId) {
        User user = getProfile(userId);
        String key = user.getAvatarStorageKey();
        if (key == null) {
            return user;
        }
        UUID currentId = UserPhoto.idFromKey(key);
        UserPhoto current = currentId == null ? null : photoRepository.findById(currentId).filter(p -> p.getUserId().equals(userId)).orElse(null);
        if (current != null) return deletePhoto(userId, current.getId());
        user.clearAvatar();
        User saved = userRepository.save(user);
        publishUserUpdated(userId);
        deleteFileAfterCommit(key);
        return saved;
    }

    /** #331: история основных фото, новые первыми (первое — текущее). */
    @Transactional(readOnly = true)
    public List<UserPhoto> photos(UUID userId, String kind) {
        return photoRepository.findByUser(userId, kind);
    }

    /** #331: удалить своё фото из истории; текущее — основным становится следующее по свежести (или без аватарки). */
    @Transactional
    public User deletePhoto(UUID userId, UUID photoId) {
        UserPhoto photo = ownPhoto(userId, photoId);
        User user = getProfile(userId);
        photoRepository.delete(photo.getId());
        deleteFileAfterCommit(photo.getStorageKey());
        if (UserPhoto.MAIN.equals(photo.getKind()) && photo.getStorageKey().equals(user.getAvatarStorageKey())) {
            var next = photoRepository.findByUser(userId, UserPhoto.MAIN).stream().filter(p -> !p.getId().equals(photoId)).findFirst();
            if (next.isPresent()) user.setAvatarStorageKey(next.get().getStorageKey());
            else user.clearAvatar();
            user = userRepository.save(user);
        }
        publishUserUpdated(userId);
        return user;
    }

    /** #331: снова сделать фото из истории основным (оно поднимается наверх истории). */
    @Transactional
    public User setMainPhoto(UUID userId, UUID photoId) {
        UserPhoto photo = ownPhoto(userId, photoId);
        if (!UserPhoto.MAIN.equals(photo.getKind())) throw ApiException.validation("photo is not a profile photo");
        photo.touch(Instant.now());
        photoRepository.save(photo);
        User user = getProfile(userId);
        user.setAvatarStorageKey(photo.getStorageKey());
        User saved = userRepository.save(user);
        publishUserUpdated(userId);
        return saved;
    }

    private UserPhoto ownPhoto(UUID userId, UUID photoId) {
        return photoRepository.findById(photoId).filter(p -> p.getUserId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("photo"));
    }

    /** #331: отдача фото по id без авторизации (id не угадывается); 404 — нет такого фото у пользователя. */
    @Transactional(readOnly = true)
    public PublicAvatar getPublicPhoto(UUID userId, UUID photoId) {
        UserPhoto photo = photoRepository.findById(photoId).filter(p -> p.getUserId().equals(userId))
                .orElseThrow(() -> ApiException.notFound("avatar"));
        try {
            return new PublicAvatar(fileStorage.get(photo.getStorageKey()), contentTypeOf(photo.getStorageKey()));
        } catch (RuntimeException e) {
            throw ApiException.notFound("avatar");
        }
    }

    /** #332: удалить фото по ключу (запись истории и файл после коммита). */
    void dropPhotoByKey(UUID userId, String key) {
        UUID id = UserPhoto.idFromKey(key);
        if (id != null) photoRepository.findById(id).filter(p -> p.getUserId().equals(userId)).ifPresent(p -> photoRepository.delete(p.getId()));
        deleteFileAfterCommit(key);
    }

    /**
     * Публичная отдача без авторизации: 404, если аватарки нет. storageKey наружу не отдаём.
     * #332: старая ссылка /api/public/avatars/{userId} не знает зрителя — основное фото отдаёт, только если оно
     * открыто всем без исключений; иначе — публичное фото (или 404).
     */
    @Transactional(readOnly = true)
    public PublicAvatar getPublicAvatar(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> ApiException.notFound("avatar"));
        boolean open = !AvatarPrivacyService.NOBODY.equals(user.getAvatarPrivacy()) && !Boolean.TRUE.equals(user.getAvatarPrivacyExceptions());
        String key = open ? user.getAvatarStorageKey() : user.getPublicAvatarStorageKey();
        if (key == null || key.isBlank()) {
            throw ApiException.notFound("avatar");
        }
        try {
            return new PublicAvatar(fileStorage.get(key), contentTypeOf(key));
        } catch (RuntimeException e) {
            throw ApiException.notFound("avatar");
        }
    }

    /** Поиск по @nickname: срезать ведущий '@', префикс без учёта регистра, min 1 символ, limit 20, без себя. */
    @Transactional(readOnly = true)
    public List<ProfileView> searchByNickname(UUID currentUserId, String rawQuery) {
        String normalized = rawQuery == null ? "" : rawQuery.trim();
        if (normalized.startsWith("@")) {
            normalized = normalized.substring(1).trim();
        }
        if (normalized.isEmpty()) {
            throw ApiException.validation("search query must be at least 1 character");
        }
        String prefix = normalized.toLowerCase(Locale.ROOT);
        var found = new java.util.ArrayList<>(userRepository.searchByPrefix(prefix, currentUserId, 20));
        // #690: бота находим только по точному username (BOT/SYSTEM в префиксный поиск не попадают)
        userRepository.findByUsernameIgnoreCase(prefix)
                .filter(u -> (u.isBot() || u.getId().equals(ru.spiritus.domain.BotFather.ID)
                        || u.getId().equals(ru.spiritus.domain.SystemAccount.ID)) && !u.getId().equals(currentUserId))
                .ifPresent(b -> found.add(0, b));
        // #313: присутствие пачкой (MGET), а не hasKey на каждого найденного
        var online = presencePort.onlineAmong(found.stream().map(u -> u.getId()).toList());
        var music = presencePort.musicAmong(found.stream().map(u -> u.getId()).toList());
        return found.stream().map(u -> new ProfileView(u, online.contains(u.getId()), music.get(u.getId()))).toList();
    }


    // --- Папки чатов (серверные, максимум 10 на пользователя) ---

    @Transactional(readOnly = true)
    public List<ChatFolderView> listChatFolders(UUID userId) {
        var folders = userRepository.findFoldersByUserId(userId);
        // #313: счётчики чатов всех папок — одним group by
        var counts = userRepository.countChatsByFolder(userId, folders.stream().map(f -> f.getId()).toList());
        return folders.stream().map(folder -> new ChatFolderView(folder, counts.getOrDefault(folder.getId(), 0L))).toList();
    }

    @Transactional
    public ChatFolder createChatFolder(UUID userId, String title, String color, Integer sortOrder) {
        long count = userRepository.countFoldersByUserId(userId);
        if (count >= 10) {
            throw ApiException.validation("maximum of 10 chat folders per user");
        }
        validateFolderColor(color);
        ChatFolder folder;
        try {
            folder = ChatFolder.create(userId, title, color, sortOrder == null ? (int) count : sortOrder);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        ChatFolder saved = userRepository.saveFolder(folder);
        publishUserUpdated(userId);
        return saved;
    }

    @Transactional
    public ChatFolder updateChatFolder(UUID userId, UUID folderId, String title, String color, Integer sortOrder) {
        ChatFolder folder = ownFolderOr404(userId, folderId);
        validateFolderColor(color);
        try {
            folder.update(title, color, sortOrder);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        ChatFolder saved = userRepository.saveFolder(folder);
        publishUserUpdated(userId);
        return saved;
    }

    /** При удалении папки чаты не трогаем — только снимаем назначение. */
    @Transactional
    public void deleteChatFolder(UUID userId, UUID folderId) {
        ChatFolder folder = ownFolderOr404(userId, folderId);
        userRepository.clearFolderAssignments(folderId);
        userRepository.deleteFolder(folder);
        publishUserUpdated(userId);
    }

    /** Поместить свой чат в свою папку или убрать из неё (folderId=null). */
    @Transactional
    public void assignChatToFolder(UUID userId, UUID chatId, UUID folderId) {
        ChatParticipant participant = chatRepository.findParticipant(chatId, userId)
                .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        if (folderId != null) {
            ownFolderOr404(userId, folderId);
        }
        participant.setChatFolderId(folderId);
        chatRepository.saveParticipant(participant);
        // #48: назначение папки — только своё состояние списка; другим устройствам автора — chat.updated.
        eventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.CHAT_UPDATED, chatId, userId, null, Instant.now()));
    }

    private ChatFolder ownFolderOr404(UUID userId, UUID folderId) {
        ChatFolder folder = userRepository.findFolderById(folderId)
                .orElseThrow(() -> ApiException.notFound("chat folder"));
        if (!folder.getUserId().equals(userId)) {
            throw ApiException.notFound("chat folder");
        }
        return folder;
    }

    private void validateFolderColor(String color) {
        if (color != null && color.length() > 16) {
            throw ApiException.validation("color must be at most 16 characters");
        }
    }

    /** #48: лёгкое user.updated после коммита — другим устройствам пользователя и собеседникам; в БД не пишется. */
    public void publishUserUpdated(UUID userId) {
        eventPublisher.publishChatEvent(new ChatEvent(
                ChatEvent.USER_UPDATED, null, userId, null, Instant.now()));
    }

    /** Дешёвый online: ключ presence:{userId} в Redis с TTL ~150 с; продлевает клиент на переднем плане (#93). */
    public void touchPresence(UUID userId) {
        presencePort.touch(userId);
    }

    /** #334: «Исполнитель — Трек» в Redis на 60 с; пустые части → просто снять. */
    public void setNowPlaying(UUID userId, String artist, String title) {
        String a = artist == null ? "" : artist.trim();
        String t = title == null ? "" : title.trim();
        if (t.isEmpty()) { clearNowPlaying(userId); return; }
        String text = a.isEmpty() ? t : a + " — " + t;
        String before = presencePort.musicAmong(java.util.List.of(userId)).get(userId);
        presencePort.setMusic(userId, text);
        // #573: собеседникам — user.updated только при смене трека (продление раз в 30 с событий не шлёт).
        if (!text.equals(before)) publishUserUpdated(userId);
    }

    public void clearNowPlaying(UUID userId) {
        String before = presencePort.musicAmong(java.util.List.of(userId)).get(userId);
        presencePort.clearMusic(userId);
        if (before != null) publishUserUpdated(userId);
    }

    /** #93: приложение ушло в фон — снять online и записать lastSeenAt (демон SSE продолжает слушать сообщения). */
    @Transactional
    public void clearPresence(UUID userId) {
        presencePort.delete(userId);
        userRepository.findById(userId).ifPresent(user -> {
            user.markSeen(Instant.now());
            userRepository.save(user);
        });
    }

    /** #333: удалить файл после коммита. */
    void deleteFileLater(String storageKey) { deleteFileAfterCommit(storageKey); }

    private void deleteFileAfterCommit(String storageKey) {
        Runnable delete = () -> {
            try {
                fileStorage.delete(storageKey);
            } catch (RuntimeException e) {
                log.warn("failed to delete old avatar file {}: {}", storageKey, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { delete.run(); }
            });
        } else {
            delete.run();
        }
    }

    /** Чистый текст: trim, пустой -> null; >255 после trim, управляющие символы и HTML-разметка (< или >) — 400. */
    static String cleanStatus(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 255) {
            throw ApiException.validation("statusText must be at most 255 characters");
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (Character.isISOControl(c)) {
                throw ApiException.validation("statusText must not contain control characters");
            }
            if (c == '<' || c == '>') {
                throw ApiException.validation("statusText must be plain text without HTML markup");
            }
        }
        return trimmed;
    }

    static String contentTypeOf(String storageKey) {
        String lower = storageKey.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        return "application/octet-stream";
    }
}
