package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ContactOverrideRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.domain.ContactOverride;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserPhoto;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * #333: своё имя и фото другого пользователя — видно только владельцу (на всех его устройствах). Подставляются
 * сервером во все ответы для этого зрителя; смена имени, фото и приватности самим пользователем на них не влияет.
 * Переопределения зрителя загружаются одним запросом на HTTP-запрос.
 */
@Service
public class ContactOverrideService {
    private final ContactOverrideRepository repo;
    private final UserService userService;
    private final FileStorage fileStorage;

    public ContactOverrideService(ContactOverrideRepository repo, UserService userService, FileStorage fileStorage) {
        this.repo = repo;
        this.userService = userService;
        this.fileStorage = fileStorage;
    }

    @Transactional(readOnly = true)
    public List<ContactOverride> list(UUID ownerId) { return repo.findByOwner(ownerId); }

    /** Своё имя; null/пусто — вернуть настоящее. */
    @Transactional
    public ContactOverride setName(UUID ownerId, UUID targetId, String name) {
        checkTarget(ownerId, targetId);
        String n = name == null ? null : name.strip();
        if (n != null && n.isEmpty()) n = null;
        if (n != null && n.length() > ContactOverride.MAX_NAME) throw ApiException.validation("name is too long");
        if (n != null && n.chars().anyMatch(Character::isISOControl)) throw ApiException.validation("name contains control characters");
        ContactOverride cur = repo.find(ownerId, targetId).orElse(null);
        return store(ownerId, targetId, cur, n, cur == null ? null : cur.avatarStorageKey());
    }

    /** Своё фото контакта (как аватарка: JPEG/PNG/GIF/WebP, ≤ 10 МБ). */
    @Transactional
    public ContactOverride setAvatar(UUID ownerId, UUID targetId, String contentType, long size, InputStream input) {
        checkTarget(ownerId, targetId);
        String key = userService.storeFile(contentType, size, input);
        ContactOverride cur = repo.find(ownerId, targetId).orElse(null);
        String old = cur == null ? null : cur.avatarStorageKey();
        ContactOverride saved = store(ownerId, targetId, cur, cur == null ? null : cur.displayName(), key);
        if (old != null) userService.deleteFileLater(old);
        return saved;
    }

    @Transactional
    public ContactOverride resetAvatar(UUID ownerId, UUID targetId) {
        ContactOverride cur = repo.find(ownerId, targetId).orElse(null);
        if (cur == null || cur.avatarStorageKey() == null) return cur;
        userService.deleteFileLater(cur.avatarStorageKey());
        return store(ownerId, targetId, cur, cur.displayName(), null);
    }

    private ContactOverride store(UUID ownerId, UUID targetId, ContactOverride cur, String name, String key) {
        ContactOverride next = new ContactOverride(cur == null ? UUID.randomUUID() : cur.id(), ownerId, targetId, name, key, Instant.now());
        ContactOverride result;
        if (next.isEmpty()) { if (cur != null) repo.delete(cur.id()); result = null; }
        else result = repo.save(next);
        userService.publishUserUpdated(ownerId); // свои устройства перечитывают профиль и списки
        return result;
    }

    private void checkTarget(UUID ownerId, UUID targetId) {
        if (ownerId.equals(targetId)) throw ApiException.validation("cannot rename yourself here");
        userService.getProfile(targetId);
    }

    /** Отдача своего фото контакта без авторизации: id переопределения + id фото не угадываются. */
    @Transactional(readOnly = true)
    public UserService.PublicAvatar getAvatar(UUID overrideId, UUID photoId) {
        ContactOverride o = repo.findById(overrideId).orElseThrow(() -> ApiException.notFound("avatar"));
        if (o.avatarStorageKey() == null || !photoId.equals(UserPhoto.idFromKey(o.avatarStorageKey()))) throw ApiException.notFound("avatar");
        try {
            return new UserService.PublicAvatar(fileStorage.get(o.avatarStorageKey()), UserService.contentTypeOf(o.avatarStorageKey()));
        } catch (RuntimeException e) {
            throw ApiException.notFound("avatar");
        }
    }

    // ---------- подстановка для зрителя ----------

    /** Переопределение зрителя для пользователя (кэш на HTTP-запрос). */
    public ContactOverride forViewer(UUID viewerId, UUID targetId) {
        if (viewerId == null || viewerId.equals(targetId)) return null;
        return byViewer(viewerId).get(targetId);
    }

    public String nameFor(UUID viewerId, User u) {
        ContactOverride o = forViewer(viewerId, u.getId());
        return o != null && o.displayName() != null ? o.displayName() : u.getDisplayName();
    }

    /** Настоящее имя, если имя переопределено (иначе null). */
    public String realNameFor(UUID viewerId, User u) {
        ContactOverride o = forViewer(viewerId, u.getId());
        return o != null && o.displayName() != null ? u.getDisplayName() : null;
    }

    /** Ссылка на своё фото контакта или null. */
    public String avatarUrlFor(UUID viewerId, UUID targetId) {
        ContactOverride o = forViewer(viewerId, targetId);
        return o == null ? null : urlOf(o);
    }

    public static String urlOf(ContactOverride o) {
        UUID pid = UserPhoto.idFromKey(o.avatarStorageKey());
        return pid == null ? null : "/api/public/contact-avatars/" + o.id() + "/" + pid;
    }

    @SuppressWarnings("unchecked")
    private Map<UUID, ContactOverride> byViewer(UUID viewerId) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        String k = "contactOverrides:" + viewerId;
        if (attrs != null) {
            Object hit = attrs.getAttribute(k, RequestAttributes.SCOPE_REQUEST);
            if (hit != null) return (Map<UUID, ContactOverride>) hit;
        }
        Map<UUID, ContactOverride> map = repo.findByOwner(viewerId).stream().collect(Collectors.toMap(ContactOverride::targetId, Function.identity(), (a, b) -> a));
        if (attrs != null) attrs.setAttribute(k, map, RequestAttributes.SCOPE_REQUEST);
        return map;
    }
}
