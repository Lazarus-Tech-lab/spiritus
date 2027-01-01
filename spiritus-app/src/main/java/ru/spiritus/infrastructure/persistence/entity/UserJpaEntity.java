package ru.spiritus.infrastructure.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import ru.spiritus.domain.SystemRole;
import ru.spiritus.domain.UserKind;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserJpaEntity {
    @Id
    @Column(nullable = false)
    private UUID id;

    @Column(nullable = false, unique = true, length = 64)
    private String username;

    @Column(name = "display_name", nullable = false, length = 128)
    private String displayName;

    @Column(name = "password_hash", nullable = false, columnDefinition = "TEXT")
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SystemRole role;

    @Column(name = "avatar_storage_key", columnDefinition = "TEXT")
    private String avatarStorageKey;

    /** #332: режим видимости фото (null — все), есть ли исключения, публичное фото. */
    @Column(name = "avatar_privacy", length = 16)
    private String avatarPrivacy;

    @Column(name = "avatar_privacy_exceptions")
    private Boolean avatarPrivacyExceptions;

    @Column(name = "public_avatar_storage_key", columnDefinition = "TEXT")
    private String publicAvatarStorageKey;

    @Column(name = "status_text", length = 255)
    private String statusText;

    @Column(name = "last_seen_at")
    private Instant lastSeenAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** #690: USER | BOT | SYSTEM. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private UserKind kind = UserKind.USER;

    /** #690: числовой id для клиентов/Bot API; выдаётся при первом insert, дальше не меняется. */
    @Column(name = "tg_num", unique = true, updatable = false)
    private Long tgNum;

    protected UserJpaEntity() {}

    public UserJpaEntity(UUID id, String username, String displayName, String passwordHash, SystemRole role,
                         String avatarStorageKey, String statusText, Instant lastSeenAt,
                         Instant createdAt, Instant updatedAt) {
        this.id = id; this.username = username; this.displayName = displayName;
        this.passwordHash = passwordHash; this.role = role; this.avatarStorageKey = avatarStorageKey;
        this.statusText = statusText; this.lastSeenAt = lastSeenAt;
        this.createdAt = createdAt; this.updatedAt = updatedAt;
    }
    public UUID getId() { return id; }
    public String getUsername() { return username; }
    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
    public SystemRole getRole() { return role; }
    public String getAvatarStorageKey() { return avatarStorageKey; }
    public String getStatusText() { return statusText; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public String getAvatarPrivacy() { return avatarPrivacy; }
    public Boolean getAvatarPrivacyExceptions() { return avatarPrivacyExceptions; }
    public String getPublicAvatarStorageKey() { return publicAvatarStorageKey; }

    public UserKind getKind() { return kind; }
    public Long getTgNum() { return tgNum; }
    public UserJpaEntity withKindAndNum(UserKind kind, Long tgNum) {
        this.kind = kind == null ? UserKind.USER : kind;
        this.tgNum = tgNum;
        return this;
    }

    /** #465: кто может звонить (null = CONTACTS). */
    @Column(name = "calls_privacy", length = 16)
    private String callsPrivacy;

    public String getCallsPrivacy() { return callsPrivacy; }
    public UserJpaEntity withCallsPrivacy(String callsPrivacy) { this.callsPrivacy = callsPrivacy; return this; }

    /** #697: отписка от «Что нового». */
    @Column(name = "release_notes_optout", nullable = false)
    private boolean releaseNotesOptout;

    public boolean isReleaseNotesOptout() { return releaseNotesOptout; }
    public UserJpaEntity withReleaseNotesOptout(boolean v) { this.releaseNotesOptout = v; return this; }

    public UserJpaEntity withPrivacy(String avatarPrivacy, Boolean exceptions, String publicAvatarStorageKey) {
        this.avatarPrivacy = avatarPrivacy;
        this.avatarPrivacyExceptions = exceptions;
        this.publicAvatarStorageKey = publicAvatarStorageKey;
        return this;
    }
}
