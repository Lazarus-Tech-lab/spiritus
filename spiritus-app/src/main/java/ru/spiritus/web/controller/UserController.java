package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.PushService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.User;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.UserWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
@Tag(name = "Users")
@SecurityRequirement(name = "bearerAuth")
public class UserController {
    private final UserService userService;
    private final PushService pushService;
    private final ApiMapper mapper;
    private final ru.spiritus.application.service.ChatBackgroundService chatBackgroundService;
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.AvatarPrivacyService avatarPrivacy;
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.ContactOverrideService contactOverrides;
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.UserContactService userContacts;

    public UserController(UserService userService, PushService pushService, ApiMapper mapper,
                          ru.spiritus.application.service.ChatBackgroundService chatBackgroundService) {
        this.userService = userService;
        this.pushService = pushService;
        this.mapper = mapper;
        this.chatBackgroundService = chatBackgroundService;
    }

    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.AuthService authService;
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.infrastructure.security.SessionStatusCache sessionStatus;

    /** #704: смена пароля; остальные сеансы отзываются, текущий остаётся. */
    @PostMapping("/me/password")
    @Operation(summary = "Сменить пароль (остальные сеансы завершаются)")
    public ResponseEntity<Void> changePassword(@AuthenticationPrincipal AuthenticatedUser principal,
                                               @Valid @RequestBody UserWebDtos.ChangePasswordRequest req) {
        authService.changePassword(principal.userId(), principal.sessionId(), req.currentPassword(), req.newPassword());
        sessionStatus.clear();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(summary = "Мой профиль")
    public UserWebDtos.UserResponse me(@AuthenticationPrincipal AuthenticatedUser principal) {
        userService.touchPresence(principal.userId());
        return mapper.toUserResponse(userService.getProfileView(principal.userId()));
    }

    @PostMapping("/me/presence")
    @Operation(summary = "Я на переднем плане: продлить online (TTL ~150 с, клиент шлёт раз в ~60 с; #93)")
    public ResponseEntity<Void> presenceOn(@AuthenticationPrincipal AuthenticatedUser principal) {
        userService.touchPresence(principal.userId());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me/presence")
    @Operation(summary = "Я ушёл в фон: снять online и записать lastSeenAt (#93)")
    public ResponseEntity<Void> presenceOff(@AuthenticationPrincipal AuthenticatedUser principal) {
        userService.clearPresence(principal.userId());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/me/presence/music")
    @Operation(summary = "Сейчас слушаю: «Исполнитель — Трек» в Redis на 60 с, клиент продлевает (#334)")
    public ResponseEntity<Void> musicOn(@AuthenticationPrincipal AuthenticatedUser principal,
                                        @jakarta.validation.Valid @RequestBody UserWebDtos.NowPlayingRequest request) {
        userService.setNowPlaying(principal.userId(), request.artist(), request.title());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me/presence/music")
    @Operation(summary = "Перестал слушать: снять статус (#334)")
    public ResponseEntity<Void> musicOff(@AuthenticationPrincipal AuthenticatedUser principal) {
        userService.clearNowPlaying(principal.userId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/push-registrations")
    @Operation(summary = "Мои push-регистрации UnifiedPush (максимум 10 на пользователя) (#11)")
    public List<UserWebDtos.PushRegistrationResponse> pushRegistrations(@AuthenticationPrincipal AuthenticatedUser principal) {
        return pushService.list(principal.userId()).stream()
                .map(mapper::toPushRegistrationResponse)
                .toList();
    }

    @PostMapping("/me/push-registrations")
    @Operation(summary = "Зарегистрировать push-endpoint дистрибьютора (идемпотентный upsert по endpoint) (#11)")
    public ResponseEntity<UserWebDtos.PushRegistrationResponse> registerPush(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                             @Valid @RequestBody UserWebDtos.PushRegistrationRequest request) {
        var registration = pushService.register(principal.userId(), request.endpoint(), request.distributor());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toPushRegistrationResponse(registration));
    }

    @DeleteMapping("/me/push-registrations/{id}")
    @Operation(summary = "Удалить push-регистрацию (#11)")
    public ResponseEntity<Void> deletePushRegistration(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID id) {
        pushService.delete(principal.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/me")
    @Operation(summary = "Обновить displayName и statusText")
    public UserWebDtos.UserResponse updateMe(@AuthenticationPrincipal AuthenticatedUser principal,
                                             @Valid @RequestBody UserWebDtos.UpdateProfileRequest request) {
        User updated = userService.updateProfile(principal.userId(), request.displayName(), request.statusText());
        return mapper.toUserResponse(updated, userService.getProfileView(principal.userId()).online());
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Установить аватарку (multipart; JPEG/PNG/WebP; до 10 МБ)")
    public UserWebDtos.UserResponse setAvatar(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @RequestParam("file") MultipartFile file) {
        try {
            User updated = userService.setAvatar(principal.userId(), file.getContentType(), file.getSize(), file.getInputStream());
            return mapper.toUserResponse(updated, userService.getProfileView(principal.userId()).online());
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
    }

    @DeleteMapping("/me/avatar")
    @Operation(summary = "Удалить аватарку")
    public UserWebDtos.UserResponse deleteAvatar(@AuthenticationPrincipal AuthenticatedUser principal) {
        User updated = userService.deleteAvatar(principal.userId());
        return mapper.toUserResponse(updated, userService.getProfileView(principal.userId()).online());
    }

    // ---------- #331: история фото профиля ----------

    @GetMapping("/{userId}/photos")
    @Operation(summary = "История фото профиля, новые первыми (первое — текущее)")
    public java.util.List<UserWebDtos.UserPhotoResponse> photos(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId) {
        // #332: кому основное фото не видно — только публичное (история скрыта).
        User owner = userService.getProfile(userId);
        if (!avatarPrivacy.canSeeMain(principal.userId(), owner)) {
            String url = ru.spiritus.application.service.AvatarPrivacyService.publicUrl(owner);
            UUID id = ru.spiritus.domain.UserPhoto.idFromKey(owner.getPublicAvatarStorageKey());
            return url == null ? java.util.List.of() : java.util.List.of(new UserWebDtos.UserPhotoResponse(id, url, owner.getUpdatedAt()));
        }
        return userService.photos(userId, ru.spiritus.domain.UserPhoto.MAIN).stream()
                .map(p -> new UserWebDtos.UserPhotoResponse(p.getId(), ApiMapper.photoUrl(userId, p.getId()), p.getCreatedAt()))
                .toList();
    }

    // ---------- #333: своё имя и фото для контакта (видно только мне) ----------

    @GetMapping("/me/contact-overrides")
    @Operation(summary = "Мои имена и фото для контактов")
    public java.util.List<UserWebDtos.ContactOverrideResponse> contactOverrides(@AuthenticationPrincipal AuthenticatedUser principal) {
        return contactOverrides.list(principal.userId()).stream().map(UserController::toOverride).toList();
    }

    @PutMapping("/{userId}/contact/name")
    @Operation(summary = "Своё имя для пользователя (пусто — вернуть настоящее)")
    public UserWebDtos.UserResponse setContactName(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId,
                                                   @Valid @RequestBody UserWebDtos.ContactNameRequest r) {
        contactOverrides.setName(principal.userId(), userId, r.displayName());
        return mapper.toUserResponse(userService.getProfileView(userId));
    }

    @PostMapping(value = "/{userId}/contact/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Своё фото для пользователя (видно только мне)")
    public UserWebDtos.UserResponse setContactAvatar(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId,
                                                     @RequestParam("file") MultipartFile file) {
        try {
            contactOverrides.setAvatar(principal.userId(), userId, file.getContentType(), file.getSize(), file.getInputStream());
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
        return mapper.toUserResponse(userService.getProfileView(userId));
    }

    @DeleteMapping("/{userId}/contact/avatar")
    @Operation(summary = "Убрать своё фото для пользователя")
    public UserWebDtos.UserResponse resetContactAvatar(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId) {
        contactOverrides.resetAvatar(principal.userId(), userId);
        return mapper.toUserResponse(userService.getProfileView(userId));
    }

    // ---------- #504: контакты ----------

    @GetMapping("/me/contacts")
    @Operation(summary = "Мои контакты по отображаемому имени (cursor, limit)")
    public UserWebDtos.ContactPageResponse contacts(@AuthenticationPrincipal AuthenticatedUser principal,
                                                    @RequestParam(value = "cursor", required = false) String cursor,
                                                    @RequestParam(value = "limit", defaultValue = "50") int limit) {
        var page = userContacts.list(principal.userId(), cursor, limit);
        return new UserWebDtos.ContactPageResponse(
                page.items().stream().map(mapper::toUserResponse).toList(), page.nextCursor());
    }

    @PutMapping("/{userId}/contact")
    @Operation(summary = "Добавить в контакты (идемпотентно; name необязательно — также своё имя)")
    public ResponseEntity<Void> addContact(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId,
                                           @Valid @RequestBody(required = false) UserWebDtos.AddContactRequest r) {
        userContacts.add(principal.userId(), userId, r == null ? null : r.name());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{userId}/contact")
    @Operation(summary = "Убрать из контактов (идемпотентно; своё имя не трогает)")
    public ResponseEntity<Void> removeContact(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID userId) {
        userContacts.remove(principal.userId(), userId);
        return ResponseEntity.noContent().build();
    }

    private static UserWebDtos.ContactOverrideResponse toOverride(ru.spiritus.domain.ContactOverride o) {
        return new UserWebDtos.ContactOverrideResponse(o.targetId(), o.displayName(),
                o.avatarStorageKey() == null ? null : ru.spiritus.application.service.ContactOverrideService.urlOf(o), o.updatedAt());
    }

    // ---------- #332: приватность фото профиля ----------

    @GetMapping("/me/privacy/avatar")
    @Operation(summary = "Кто видит фото профиля: режим, исключения, публичное фото")
    public UserWebDtos.AvatarPrivacyResponse avatarPrivacy(@AuthenticationPrincipal AuthenticatedUser principal) {
        return toPrivacyResponse(principal.userId(), avatarPrivacy.settings(principal.userId()));
    }

    @PutMapping("/me/privacy/avatar")
    @Operation(summary = "Задать, кто видит фото профиля (EVERYBODY + deny* | NOBODY + allow*)")
    public UserWebDtos.AvatarPrivacyResponse setAvatarPrivacy(@AuthenticationPrincipal AuthenticatedUser principal,
                                                              @Valid @RequestBody UserWebDtos.AvatarPrivacyRequest r) {
        var s = avatarPrivacy.update(principal.userId(), r.visibility(), r.allowUserIds(), r.denyUserIds(), r.allowChatIds(), r.denyChatIds());
        return toPrivacyResponse(principal.userId(), s);
    }

    // ---------- #697: «Что нового» от @spiritus ----------

    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.ReleaseNotesService releaseNotes;

    @PostMapping("/me/app-version")
    @Operation(summary = "Клиент сообщает платформу (android|web) и версию; при обновлении — заметки «Что нового» от @spiritus")
    public ResponseEntity<Void> appVersion(@AuthenticationPrincipal AuthenticatedUser principal,
                                           @Valid @RequestBody UserWebDtos.AppVersionRequest r) {
        releaseNotes.reportVersion(principal.userId(), r.platform(), r.version());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me/release-notes")
    @Operation(summary = "Заметки «Что нового» версий (from, to] для диалога обновления; text=null — заметок нет")
    public UserWebDtos.ReleaseNotesResponse releaseNotesBetween(@RequestParam("from") String from, @RequestParam("to") String to) {
        return new UserWebDtos.ReleaseNotesResponse(releaseNotes.notesBetween(from, to));
    }

    @GetMapping("/me/notification-settings")
    @Operation(summary = "Настройки уведомлений: отписка от «Что нового»")
    public UserWebDtos.NotificationSettings notificationSettings(@AuthenticationPrincipal AuthenticatedUser principal) {
        return new UserWebDtos.NotificationSettings(releaseNotes.isOptOut(principal.userId()));
    }

    @PatchMapping("/me/notification-settings")
    @Operation(summary = "Изменить настройки уведомлений")
    public UserWebDtos.NotificationSettings setNotificationSettings(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                    @RequestBody UserWebDtos.NotificationSettings r) {
        return new UserWebDtos.NotificationSettings(releaseNotes.setOptOut(principal.userId(), r.releaseNotesOptOut()));
    }

    // ---------- #465: кто может мне звонить ----------

    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.CallService callService;

    @GetMapping("/me/privacy/calls")
    @Operation(summary = "Кто может мне звонить: EVERYONE | CONTACTS (по умолчанию) | NOBODY")
    public ru.spiritus.web.dto.CallWebDtos.CallsPrivacy callsPrivacy(@AuthenticationPrincipal AuthenticatedUser principal) {
        return new ru.spiritus.web.dto.CallWebDtos.CallsPrivacy(callService.privacyMode(principal.userId()));
    }

    @PutMapping("/me/privacy/calls")
    @Operation(summary = "Задать, кто может мне звонить (EVERYONE | CONTACTS | NOBODY)")
    public ru.spiritus.web.dto.CallWebDtos.CallsPrivacy setCallsPrivacy(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                         @Valid @RequestBody ru.spiritus.web.dto.CallWebDtos.CallsPrivacy r) {
        return new ru.spiritus.web.dto.CallWebDtos.CallsPrivacy(callService.setPrivacyMode(principal.userId(), r.mode()));
    }

    private UserWebDtos.AvatarPrivacyResponse toPrivacyResponse(UUID userId, ru.spiritus.application.service.AvatarPrivacyService.Settings s) {
        UUID pid = ru.spiritus.domain.UserPhoto.idFromKey(s.publicPhotoKey());
        return new UserWebDtos.AvatarPrivacyResponse(s.visibility(), s.allowUsers(), s.denyUsers(), s.allowChats(), s.denyChats(),
                pid == null ? null : ApiMapper.photoUrl(userId, pid));
    }

    @PostMapping(value = "/me/public-photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Публичное фото: его видят те, кому основное не видно (JPEG/PNG/GIF/WebP)")
    public UserWebDtos.AvatarPrivacyResponse setPublicPhoto(@AuthenticationPrincipal AuthenticatedUser principal,
                                                            @RequestParam("file") MultipartFile file) {
        try {
            avatarPrivacy.setPublicPhoto(principal.userId(), file.getContentType(), file.getSize(), file.getInputStream());
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
        return avatarPrivacy(principal);
    }

    @DeleteMapping("/me/public-photo")
    @Operation(summary = "Удалить публичное фото")
    public UserWebDtos.AvatarPrivacyResponse deletePublicPhoto(@AuthenticationPrincipal AuthenticatedUser principal) {
        avatarPrivacy.deletePublicPhoto(principal.userId());
        return avatarPrivacy(principal);
    }

    @DeleteMapping("/me/photos/{photoId}")
    @Operation(summary = "Удалить своё фото из истории (текущее — основным станет предыдущее)")
    public UserWebDtos.UserResponse deletePhoto(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID photoId) {
        User updated = userService.deletePhoto(principal.userId(), photoId);
        return mapper.toUserResponse(updated, userService.getProfileView(principal.userId()).online());
    }

    @PutMapping("/me/photos/{photoId}/main")
    @Operation(summary = "Снова сделать фото из истории основным")
    public UserWebDtos.UserResponse setMainPhoto(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID photoId) {
        User updated = userService.setMainPhoto(principal.userId(), photoId);
        return mapper.toUserResponse(updated, userService.getProfileView(principal.userId()).online());
    }

    @GetMapping("/search")
    @Operation(summary = "Поиск по @nickname: префикс username без учёта регистра, min 1 символ, limit 20, без себя")
    public List<UserWebDtos.UserResponse> search(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @RequestParam(value = "q", required = false) String q,
                                                 @RequestParam(value = "nickname", required = false) String nickname,
                                                 @RequestParam(value = "query", required = false) String query,
                                                 @RequestParam(value = "prefix", required = false) String prefix) {
        String raw = firstNonBlank(q, nickname, query, prefix);
        return userService.searchByNickname(principal.userId(), raw).stream()
                .map(mapper::toUserResponse)
                .toList();
    }

    // ---------- #318: фоны чатов ----------

    @GetMapping("/me/backgrounds")
    @Operation(summary = "Мои фоны чатов: общий (chatId = null) и свои для чатов")
    public java.util.List<UserWebDtos.ChatBackgroundResponse> backgrounds(@AuthenticationPrincipal AuthenticatedUser principal) {
        return chatBackgroundService.list(principal.userId()).stream()
                .map(b -> new UserWebDtos.ChatBackgroundResponse(b.getChatId(), b.getSpec(), b.getUpdatedAt()))
                .toList();
    }

    @PutMapping("/me/backgrounds/{target}")
    @Operation(summary = "Задать фон: target = default (общий) или id чата (только участник)")
    public UserWebDtos.ChatBackgroundResponse setBackground(@AuthenticationPrincipal AuthenticatedUser principal,
                                                            @PathVariable String target,
                                                            @Valid @RequestBody UserWebDtos.ChatBackgroundRequest request) {
        var b = chatBackgroundService.set(principal.userId(), backgroundTarget(target), request.spec());
        return new UserWebDtos.ChatBackgroundResponse(b.getChatId(), b.getSpec(), b.getUpdatedAt());
    }

    @DeleteMapping("/me/backgrounds/{target}")
    @Operation(summary = "Сбросить фон: чат — вернуть общий, default — фон темы")
    public ResponseEntity<Void> resetBackground(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable String target) {
        chatBackgroundService.reset(principal.userId(), backgroundTarget(target));
        return ResponseEntity.noContent().build();
    }

    private static UUID backgroundTarget(String target) {
        if ("default".equals(target)) return null;
        try { return UUID.fromString(target); }
        catch (IllegalArgumentException e) { throw ru.spiritus.application.exception.ApiException.validation("target must be default or chat id"); }
    }

    @GetMapping("/me/chat-folders")
    @Operation(summary = "Мои папки чатов (максимум 10 на пользователя)")
    public java.util.List<UserWebDtos.ChatFolderResponse> chatFolders(@AuthenticationPrincipal AuthenticatedUser principal) {
        return userService.listChatFolders(principal.userId()).stream()
                .map(mapper::toChatFolderResponse)
                .toList();
    }

    @PostMapping("/me/chat-folders")
    @Operation(summary = "Создать папку (title до 64 символов, color, sortOrder)")
    public ResponseEntity<UserWebDtos.ChatFolderResponse> createChatFolder(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                           @Valid @RequestBody UserWebDtos.ChatFolderRequest request) {
        var view = new ru.spiritus.application.service.UserService.ChatFolderView(
                userService.createChatFolder(principal.userId(), request.title(), request.color(), request.sortOrder()), 0);
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).body(mapper.toChatFolderResponse(view));
    }

    @PatchMapping("/me/chat-folders/{folderId}")
    @Operation(summary = "Переименовать / перекрасить / пересортировать папку")
    public UserWebDtos.ChatFolderResponse updateChatFolder(@AuthenticationPrincipal AuthenticatedUser principal,
                                                           @PathVariable UUID folderId,
                                                           @Valid @RequestBody UserWebDtos.ChatFolderRequest request) {
        var folder = userService.updateChatFolder(principal.userId(), folderId, request.title(), request.color(), request.sortOrder());
        return userService.listChatFolders(principal.userId()).stream()
                .filter(v -> v.folder().getId().equals(folderId))
                .map(mapper::toChatFolderResponse)
                .findFirst()
                .orElseGet(() -> mapper.toChatFolderResponse(new ru.spiritus.application.service.UserService.ChatFolderView(folder, 0)));
    }

    @DeleteMapping("/me/chat-folders/{folderId}")
    @Operation(summary = "Удалить папку (чаты не удаляются, остаются без папки)")
    public ResponseEntity<Void> deleteChatFolder(@AuthenticationPrincipal AuthenticatedUser principal,
                                                 @PathVariable UUID folderId) {
        userService.deleteChatFolder(principal.userId(), folderId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{userId}")
    @Operation(summary = "Профиль пользователя")
    public UserWebDtos.UserResponse byId(@AuthenticationPrincipal AuthenticatedUser principal,
                                         @PathVariable UUID userId) {
        return mapper.toUserResponse(userService.getProfileView(userId));
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
