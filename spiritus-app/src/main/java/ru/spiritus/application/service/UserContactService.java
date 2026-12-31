package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.UserContactRepository;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * #504: контакты (отдельная сущность, как в Telegram). ContactOverride (имя «для себя») остаётся независимым:
 * добавление с именем лишь дополнительно ставит override. Блокировок в проекте пока нет — их правила не применяются.
 */
@Service
public class UserContactService {
    public record Page(List<UserService.ProfileView> items, String nextCursor) {}

    private final UserContactRepository repo;
    private final UserService userService;
    private final ContactOverrideService overrides;

    public UserContactService(UserContactRepository repo, UserService userService, ContactOverrideService overrides) {
        this.repo = repo;
        this.userService = userService;
        this.overrides = overrides;
    }

    /** Идемпотентно. name (необязательно) → ContactOverride. */
    @Transactional
    public void add(UUID ownerId, UUID contactId, String name) {
        if (ownerId.equals(contactId)) throw ApiException.validation("cannot add yourself to contacts");
        // 404, если нет; #690: бот/системный аккаунт в контакты не добавляется
        if (!userService.getProfile(contactId).isHuman()) throw ApiException.validation("bots and system accounts cannot be contacts");
        repo.add(ownerId, contactId);
        if (name != null && !name.isBlank()) overrides.setName(ownerId, contactId, name);
        else userService.publishUserUpdated(ownerId);
    }

    /** Идемпотентно; override не трогает. */
    @Transactional
    public void remove(UUID ownerId, UUID contactId) {
        repo.remove(ownerId, contactId);
        userService.publishUserUpdated(ownerId);
    }

    /** Для приватности звонков (#465). */
    @Transactional(readOnly = true)
    public boolean isContact(UUID owner, UUID other) {
        if (owner == null || other == null || owner.equals(other)) return false;
        return repo.exists(owner, other);
    }

    /** inContacts для зрителя: контакты грузятся один раз на HTTP-запрос (без N+1). */
    public boolean inContactsFor(UUID viewerId, UUID targetId) {
        if (viewerId == null || viewerId.equals(targetId)) return false;
        return idsOf(viewerId).contains(targetId);
    }

    /** Список контактов по отображаемому имени (с учётом override); cursor — смещение. */
    @Transactional(readOnly = true)
    public Page list(UUID ownerId, String cursor, int limit) {
        int lim = Math.max(1, Math.min(limit, 200));
        int offset = 0;
        if (cursor != null && !cursor.isBlank()) {
            try { offset = Math.max(0, Integer.parseInt(cursor)); }
            catch (NumberFormatException e) { throw ApiException.validation("invalid cursor"); }
        }
        List<UserService.ProfileView> sorted = userService.getProfileViews(repo.findContactIds(ownerId)).values().stream()
                .filter(v -> v.user().isHuman())
                .sorted(Comparator.comparing((UserService.ProfileView v) -> overrides.nameFor(ownerId, v.user()).toLowerCase())
                        .thenComparing(v -> v.user().getId()))
                .toList();
        if (offset >= sorted.size()) return new Page(List.of(), null);
        int end = Math.min(sorted.size(), offset + lim);
        return new Page(sorted.subList(offset, end), end < sorted.size() ? String.valueOf(end) : null);
    }

    @SuppressWarnings("unchecked")
    private Set<UUID> idsOf(UUID viewerId) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        String k = "userContacts:" + viewerId;
        if (attrs != null) {
            Object hit = attrs.getAttribute(k, RequestAttributes.SCOPE_REQUEST);
            if (hit != null) return (Set<UUID>) hit;
        }
        Set<UUID> ids = new HashSet<>(repo.findContactIds(viewerId));
        if (attrs != null) attrs.setAttribute(k, ids, RequestAttributes.SCOPE_REQUEST);
        return ids;
    }
}
