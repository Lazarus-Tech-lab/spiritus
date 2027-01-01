package ru.spiritus.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Domain: User. Без Spring/JPA. */
public class User {
    private UUID id;
    private String username;
    private String displayName;
    private String passwordHash;
    private SystemRole role;
    private String avatarStorageKey;
    private String statusText;
    private Instant lastSeenAt;
    private Instant createdAt;
    private Instant updatedAt;
    /** #332: кто видит фото: null/EVERYBODY — все, NOBODY — никто; есть ли исключения; публичное фото. */
    private String avatarPrivacy;
    private Boolean avatarPrivacyExceptions;
    private String publicAvatarStorageKey;
    /** #690: тип записи; для BOT username обязан оканчиваться на «bot». */
    private UserKind kind = UserKind.USER;
    /** #690: числовой id (выдаёт хранилище при первом insert; null у ещё не сохранённого). */
    private Long tgNum;

    public Long getTgNum() { return tgNum; }
    public User withTgNum(Long tgNum) { this.tgNum = tgNum; return this; }

    /** Суффикс зарезервированных за ботами имён (без учёта регистра). */
    public static final String BOT_SUFFIX = "bot";

    public static boolean endsWithBotSuffix(String username) {
        return username != null && username.trim().toLowerCase(java.util.Locale.ROOT).endsWith(BOT_SUFFIX);
    }

    public User(UUID id, String username, String displayName, String passwordHash, SystemRole role,
                String avatarStorageKey, String statusText, Instant lastSeenAt,
                Instant createdAt, Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.username = requireNonBlank(username, "username");
        this.displayName = requireNonBlank(displayName, "displayName");
        this.passwordHash = requireNonBlank(passwordHash, "passwordHash");
        this.role = Objects.requireNonNullElse(role, SystemRole.USER);
        this.avatarStorageKey = avatarStorageKey;
        this.statusText = cleanStatusText(statusText);
        this.lastSeenAt = lastSeenAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static User create(String username, String displayName, String passwordHash) {
        Instant now = Instant.now();
        return new User(UUID.randomUUID(), username, displayName, passwordHash, SystemRole.USER, null, null, null, now, now);
    }

    /** #690: создать бота/системную запись (инварианты проверяются в {@link #withKind}). */
    public static User createOfKind(UserKind kind, String username, String displayName, String passwordHash) {
        return create(username, displayName, passwordHash).withKind(kind);
    }

    /** #690: загрузка/установка типа; BOT обязан иметь username на «bot». Не меняет updatedAt. */
    public User withKind(UserKind kind) {
        UserKind k = kind == null ? UserKind.USER : kind;
        if (k == UserKind.BOT && !endsWithBotSuffix(username)) {
            throw new IllegalArgumentException("bot username must end with \"bot\"");
        }
        this.kind = k;
        return this;
    }

    public UserKind getKind() { return kind; }
    public boolean isBot() { return kind == UserKind.BOT; }
    public boolean isSystem() { return kind == UserKind.SYSTEM; }
    /** #690: BOT/SYSTEM — не человек: без присутствия, поиска, контактов и звонков. */
    public boolean isHuman() { return kind == UserKind.USER; }

    /** #694: удалённый бот — освобождает username (остаётся оканчиваться на «bot»), имя и аватар сбрасываются. */
    public void anonymizeDeletedBot() {
        this.username = "deleted" + (tgNum == null ? id.toString().substring(0, 8) : tgNum.toString()) + "bot";
        this.displayName = "Удалённый бот";
        this.avatarStorageKey = null;
        this.updatedAt = Instant.now();
    }

    public void rename(String newDisplayName) {
        this.displayName = requireNonBlank(newDisplayName, "displayName");
        this.updatedAt = Instant.now();
    }

    /** Чистый текст до 255 символов; пустой после trim очищается в null. Маркaп/управляющие символы проверяет сервис (400). */
    public void setStatusText(String newStatusText) {
        this.statusText = cleanStatusText(newStatusText);
        if (newStatusText != null) {
            this.updatedAt = Instant.now();
        }
    }

    public void setAvatarStorageKey(String avatarStorageKey) {
        this.avatarStorageKey = avatarStorageKey;
        this.updatedAt = Instant.now();
    }

    public void clearAvatar() {
        this.avatarStorageKey = null;
        this.updatedAt = Instant.now();
    }

    public void markSeen(Instant when) {
        this.lastSeenAt = Objects.requireNonNull(when, "when");
    }

    static String cleanStatusText(String statusText) {
        if (statusText == null) return null;
        String trimmed = statusText.trim();
        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("statusText must be at most 255 characters");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }

    static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    /** #704: смена пароля (хэш уже посчитан). */
    public void changePasswordHash(String newHash) {
        this.passwordHash = requireNonBlank(newHash, "passwordHash");
        this.updatedAt = Instant.now();
    }
    public SystemRole getRole() { return role; }
    public void setRole(SystemRole role) { this.role = Objects.requireNonNull(role, "role"); }
    public boolean isAdmin() { return role == SystemRole.ADMIN; }
    public String getAvatarStorageKey() { return avatarStorageKey; }
    public String getAvatarPrivacy() { return avatarPrivacy; }
    public Boolean getAvatarPrivacyExceptions() { return avatarPrivacyExceptions; }
    public String getPublicAvatarStorageKey() { return publicAvatarStorageKey; }

    /** #332: загрузка из хранилища (не меняет updatedAt). */
    public User withPrivacy(String avatarPrivacy, Boolean exceptions, String publicAvatarStorageKey) {
        this.avatarPrivacy = avatarPrivacy;
        this.avatarPrivacyExceptions = exceptions;
        this.publicAvatarStorageKey = publicAvatarStorageKey;
        return this;
    }

    /** #332: сменить режим видимости фото (updatedAt — чтобы клиенты перечитали аватарку). */
    public void setAvatarPrivacy(String avatarPrivacy, boolean hasExceptions) {
        this.avatarPrivacy = avatarPrivacy;
        this.avatarPrivacyExceptions = hasExceptions ? Boolean.TRUE : null;
        this.updatedAt = Instant.now();
    }

    /** #465: кто может мне звонить (EVERYONE | CONTACTS | NOBODY); null = CONTACTS. Загрузка/установка не меняет updatedAt. */
    private String callsPrivacy;
    public String getCallsPrivacy() { return callsPrivacy; }
    public User withCallsPrivacy(String callsPrivacy) { this.callsPrivacy = callsPrivacy; return this; }

    /** #697: отписка от заметок «Что нового» от @spiritus. */
    private boolean releaseNotesOptout;
    public boolean isReleaseNotesOptout() { return releaseNotesOptout; }
    public User withReleaseNotesOptout(boolean v) { this.releaseNotesOptout = v; return this; }

    public void setPublicAvatarStorageKey(String key) {
        this.publicAvatarStorageKey = key;
        this.updatedAt = Instant.now();
    }
    public String getStatusText() { return statusText; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = Objects.requireNonNull(updatedAt); }
}
