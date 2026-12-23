package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.PrivacyExceptionRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.PrivacyException;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserPhoto;

import java.io.InputStream;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * #332: кто видит фото профиля. Режим — все (EVERYBODY, по умолчанию) или никто (NOBODY); исключения — скрыть от
 * пользователей / участников чатов (при «все») или показать им (при «никто»). Кому основное не видно — видит
 * публичное фото (или ничего); история фото — тоже только тем, кому видно основное.
 * Быстрый путь: «все» без исключений — без запросов (поля в users). Исключения и участие в чатах кэшируются на запрос.
 */
@Service
public class AvatarPrivacyService {
    public static final String EVERYBODY = "EVERYBODY";
    public static final String NOBODY = "NOBODY";
    static final int MAX_EXCEPTIONS = 500;

    private final UserRepository userRepository;
    private final ChatRepository chatRepository;
    private final PrivacyExceptionRepository exceptions;
    private final UserService userService;

    public AvatarPrivacyService(UserRepository userRepository, ChatRepository chatRepository,
                                PrivacyExceptionRepository exceptions, UserService userService) {
        this.userRepository = userRepository;
        this.chatRepository = chatRepository;
        this.exceptions = exceptions;
        this.userService = userService;
    }

    public record Settings(String visibility, List<UUID> allowUsers, List<UUID> denyUsers, List<UUID> allowChats,
                           List<UUID> denyChats, String publicPhotoKey) {}

    @Transactional(readOnly = true)
    public Settings settings(UUID ownerId) {
        User u = userService.getProfile(ownerId);
        List<PrivacyException> list = exceptions.findByOwner(ownerId, PrivacyException.AVATAR);
        return new Settings(visibilityOf(u),
                pick(list, PrivacyException.ALLOW, true), pick(list, PrivacyException.DENY, true),
                pick(list, PrivacyException.ALLOW, false), pick(list, PrivacyException.DENY, false),
                u.getPublicAvatarStorageKey());
    }

    private static List<UUID> pick(List<PrivacyException> list, String mode, boolean users) {
        return list.stream().filter(e -> e.mode().equals(mode))
                .map(e -> users ? e.targetUserId() : e.targetChatId()).filter(java.util.Objects::nonNull).toList();
    }

    static String visibilityOf(User u) { return NOBODY.equals(u.getAvatarPrivacy()) ? NOBODY : EVERYBODY; }

    /** Сохранить настройку. Чаты — только свои (участник), иначе 404; пользователи — существующие. */
    @Transactional
    public Settings update(UUID ownerId, String visibility, List<UUID> allowUsers, List<UUID> denyUsers,
                           List<UUID> allowChats, List<UUID> denyChats) {
        String v = visibility == null ? EVERYBODY : visibility.trim().toUpperCase(java.util.Locale.ROOT);
        if (!EVERYBODY.equals(v) && !NOBODY.equals(v)) throw ApiException.validation("visibility must be EVERYBODY or NOBODY");
        // Исключения имеют смысл только «против» режима: при «все» — скрыть, при «никто» — показать.
        Set<UUID> users = new LinkedHashSet<>(nn(EVERYBODY.equals(v) ? denyUsers : allowUsers));
        Set<UUID> chats = new LinkedHashSet<>(nn(EVERYBODY.equals(v) ? denyChats : allowChats));
        users.remove(ownerId);
        if (users.size() + chats.size() > MAX_EXCEPTIONS) throw ApiException.validation("too many exceptions");
        if (!users.isEmpty() && userRepository.findAllById(users).size() != users.size()) throw ApiException.notFound("user");
        for (UUID c : chats) chatRepository.findParticipant(c, ownerId).orElseThrow(() -> ApiException.notFound("chat"));
        String mode = EVERYBODY.equals(v) ? PrivacyException.DENY : PrivacyException.ALLOW;
        Instant now = Instant.now();
        List<PrivacyException> list = new java.util.ArrayList<>();
        for (UUID u : users) list.add(new PrivacyException(UUID.randomUUID(), ownerId, PrivacyException.AVATAR, mode, u, null, now));
        for (UUID c : chats) list.add(new PrivacyException(UUID.randomUUID(), ownerId, PrivacyException.AVATAR, mode, null, c, now));
        exceptions.replaceAll(ownerId, PrivacyException.AVATAR, list);
        User u = userService.getProfile(ownerId);
        u.setAvatarPrivacy(EVERYBODY.equals(v) ? null : NOBODY, !list.isEmpty());
        userRepository.save(u);
        userService.publishUserUpdated(ownerId);
        return settings(ownerId);
    }

    private static <T> List<T> nn(List<T> l) { return l == null ? List.of() : l; }

    /** Публичное фото: загрузить (прошлое удаляется). */
    @Transactional
    public User setPublicPhoto(UUID ownerId, String contentType, long size, InputStream input) {
        User u = userService.getProfile(ownerId);
        String old = u.getPublicAvatarStorageKey();
        String key = userService.storePhoto(ownerId, UserPhoto.PUBLIC, contentType, size, input);
        u.setPublicAvatarStorageKey(key);
        User saved = userRepository.save(u);
        if (old != null) userService.dropPhotoByKey(ownerId, old);
        userService.publishUserUpdated(ownerId);
        return saved;
    }

    @Transactional
    public User deletePublicPhoto(UUID ownerId) {
        User u = userService.getProfile(ownerId);
        String old = u.getPublicAvatarStorageKey();
        if (old == null) return u;
        u.setPublicAvatarStorageKey(null);
        User saved = userRepository.save(u);
        userService.dropPhotoByKey(ownerId, old);
        userService.publishUserUpdated(ownerId);
        return saved;
    }

    /** Видит ли [viewerId] основное фото [owner]. */
    public boolean canSeeMain(UUID viewerId, User owner) {
        if (viewerId != null && viewerId.equals(owner.getId())) return true;
        boolean nobody = NOBODY.equals(owner.getAvatarPrivacy());
        if (!nobody && !Boolean.TRUE.equals(owner.getAvatarPrivacyExceptions())) return true;
        if (viewerId == null) return false; // зритель неизвестен — только «открыто всем»
        if (!Boolean.TRUE.equals(owner.getAvatarPrivacyExceptions())) return false;
        boolean listed = matches(viewerId, owner.getId());
        return nobody == listed; // «никто» + в списке «показать» → видит; «все» + в списке «скрыть» → не видит
    }

    /** Подходит ли зритель под исключения владельца (пользователь или участник чата из списка). */
    private boolean matches(UUID viewerId, UUID ownerId) {
        Map<String, Object> cache = requestCache();
        String key = "pv:" + ownerId + ":" + viewerId;
        Object hit = cache.get(key);
        if (hit != null) return (Boolean) hit;
        @SuppressWarnings("unchecked")
        List<PrivacyException> list = (List<PrivacyException>) cache.computeIfAbsent("px:" + ownerId,
                k -> exceptions.findByOwner(ownerId, PrivacyException.AVATAR));
        boolean result = false;
        for (PrivacyException e : list) {
            if (viewerId.equals(e.targetUserId())) { result = true; break; }
            if (e.targetChatId() != null && chatRepository.findParticipant(e.targetChatId(), viewerId).isPresent()) { result = true; break; }
        }
        cache.put(key, result);
        return result;
    }

    /** Ссылка на фото [owner] для [viewerId]: основное, публичное или null. */
    public String avatarUrlFor(UUID viewerId, User owner) {
        if (canSeeMain(viewerId, owner)) return ru.spiritus.web.mapper.ApiMapper.avatarUrlOf(owner);
        return publicUrl(owner);
    }

    public static String publicUrl(User owner) {
        String key = owner.getPublicAvatarStorageKey();
        UUID id = UserPhoto.idFromKey(key);
        return id == null ? null : ru.spiritus.web.mapper.ApiMapper.photoUrl(owner.getId(), id);
    }

    /** Кэш на время HTTP-запроса (вне запроса — одноразовый). */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> requestCache() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs == null) return new HashMap<>();
        Object c = attrs.getAttribute("avatarPrivacyCache", RequestAttributes.SCOPE_REQUEST);
        if (c == null) { c = new HashMap<String, Object>(); attrs.setAttribute("avatarPrivacyCache", c, RequestAttributes.SCOPE_REQUEST); }
        return (Map<String, Object>) c;
    }
}
