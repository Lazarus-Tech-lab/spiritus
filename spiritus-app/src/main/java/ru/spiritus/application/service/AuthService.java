package ru.spiritus.application.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.event.AllSessionsRevoked;
import ru.spiritus.application.event.NewSessionCreated;
import ru.spiritus.application.event.PasswordChanged;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.PasswordHasherPort;
import ru.spiritus.application.port.out.TokenPort;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.port.out.UserSessionRepository;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.SystemRole;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserSession;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** AuthService: register/login/refresh, сессии устройств и выход из аккаунта. При регистрации создаётся SELF-диалог. */
@Service
public class AuthService {
    public record AuthResult(User user, String accessToken, String refreshToken, long expiresInSeconds, UUID sessionId) {}
    public record RegisterCommand(String username, String displayName, String password, String deviceName, String userAgent, String ipAddress) {}
    public record LoginCommand(String username, String password, String deviceName, String userAgent, String ipAddress) {}
    public record DeviceInfo(String deviceName, String userAgent, String ipAddress) {}

    private final UserRepository userRepository;
    private final UserSessionRepository sessionRepository;
    private final PasswordHasherPort passwordHasher;
    private final TokenPort tokenPort;
    private final ChatService chatService;
    private final long refreshTokenTtlSeconds;
    private final Set<String> adminUsernames;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserRepository userRepository, UserSessionRepository sessionRepository,
                       PasswordHasherPort passwordHasher, TokenPort tokenPort, ChatService chatService,
                       @Value("${spiritus.security.refresh-token-ttl-days:7}") long refreshDays,
                       @Value("${spiritus.admin.usernames:}") String adminUsernamesCsv,
                       org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.passwordHasher = passwordHasher;
        this.tokenPort = tokenPort;
        this.chatService = chatService;
        this.refreshTokenTtlSeconds = refreshDays * 24 * 3600;
        this.adminUsernames = Arrays.stream(adminUsernamesCsv.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    @Transactional
    public AuthResult register(RegisterCommand command) {
        if (command.username() == null || command.username().isBlank()) throw ApiException.validation("username must not be blank");
        if (command.displayName() == null || command.displayName().isBlank()) throw ApiException.validation("displayName must not be blank");
        if (command.password() == null || command.password().length() < 8) throw ApiException.validation("password must be at least 8 characters");
        String username = command.username().trim();
        // #690: имена на «bot» зарезервированы за ботами
        if (User.endsWithBotSuffix(username)) {
            throw ApiException.validation("username ending with \"bot\" is reserved for bots");
        }
        // #691: имя системного аккаунта
        if (SystemAccount.isReservedUsername(username) || ru.spiritus.domain.BotFather.isReservedUsername(username)) {
            throw ApiException.validation("username is reserved");
        }
        if (userRepository.existsByUsername(username)) {
            throw ApiException.conflict("username is already taken");
        }
        User user = User.create(username, command.displayName(), passwordHasher.hash(command.password()));
        promoteIfBootstrapAdmin(user);
        User saved;
        try {
            saved = userRepository.save(user);
        } catch (RuntimeException e) {
            throw ApiException.conflict("username is already taken");
        }
        chatService.createSelfChat(saved.getId());
        return issueTokens(saved, new DeviceInfo(command.deviceName(), command.userAgent(), command.ipAddress()));
    }

    @Transactional
    public AuthResult login(LoginCommand command) {
        User user = userRepository.findByUsername(command.username() == null ? "" : command.username().trim())
                .orElseThrow(() -> ApiException.unauthorized("invalid username or password"));
        if (command.password() == null || !passwordHasher.matches(command.password(), user.getPasswordHash())) {
            throw ApiException.unauthorized("invalid username or password");
        }
        // #691: под ботом и системным аккаунтом не входят
        if (!user.isHuman()) throw ApiException.unauthorized("invalid username or password");
        user = promoteIfBootstrapAdmin(user);
        // Backfill for accounts registered before SELF-chat creation existed:
        // idempotent (returns the existing SELF chat when present).
        chatService.createSelfChat(user.getId());
        AuthResult result = issueTokens(user, new DeviceInfo(command.deviceName(), command.userAgent(), command.ipAddress()));
        // #691: уведомление о новом входе от @spiritus — после коммита, отдельной транзакцией
        events.publishEvent(new NewSessionCreated(user.getId(), result.sessionId(), truncate(command.deviceName(), 128),
                truncate(command.userAgent(), 255), truncate(command.ipAddress(), 45), Instant.now()));
        return result;
    }

    /** Ротация пары по сессии: сверить hash и срок, обновить lastActivityAt; reuse отозванной сессии — отозвать все сессии пользователя. */
    @Transactional
    public AuthResult refresh(String plainRefreshToken) {
        if (plainRefreshToken == null || plainRefreshToken.isBlank()) {
            throw ApiException.unauthorized("refresh token is missing");
        }
        UserSession session = sessionRepository.findByRefreshTokenHash(hashToken(plainRefreshToken))
                .orElseThrow(() -> ApiException.unauthorized("invalid refresh token"));
        Instant now = Instant.now();
        if (session.isRevoked()) {
            sessionRepository.revokeAllActive(session.getUserId(), now);
            throw ApiException.unauthorized("refresh token reuse detected");
        }
        if (session.isExpired(now)) {
            session.revoke(now);
            sessionRepository.save(session);
            throw ApiException.unauthorized("refresh token expired");
        }
        User user = userRepository.findById(session.getUserId())
                .orElseThrow(() -> ApiException.unauthorized("invalid refresh token"));
        String newPlain = generateRefreshToken();
        session.rotate(hashToken(newPlain), now);
        sessionRepository.save(session);
        String accessToken = tokenPort.createAccessToken(user.getId(), user.getUsername(), session.getId(), user.getRole());
        return new AuthResult(user, accessToken, newPlain, tokenPort.accessTokenTtlSeconds(), session.getId());
    }

    @Transactional(readOnly = true)
    public List<UserSession> listSessions(UUID userId) {
        return sessionRepository.findActiveByUserId(userId, Instant.now());
    }

    /** Отозвать текущую сессию (access JWT stateless доживёт до конца TTL). */
    @Transactional
    public void logout(UUID sessionId) {
        if (sessionId == null) return;
        sessionRepository.findById(sessionId).ifPresent(session -> {
            session.revoke(Instant.now());
            sessionRepository.save(session);
        });
    }

    @Transactional
    public void logoutAll(UUID userId) {
        sessionRepository.revokeAllActive(userId, Instant.now());
        events.publishEvent(new AllSessionsRevoked(userId)); // #691
    }

    /** #704: смена пароля; остальные сеансы отзываются, текущий (sid) остаётся. */
    @Transactional
    public void changePassword(UUID userId, UUID currentSessionId, String currentPassword, String newPassword) {
        User user = userRepository.findById(userId).orElseThrow(() -> ApiException.unauthorized("user not found"));
        if (currentPassword == null || !passwordHasher.matches(currentPassword, user.getPasswordHash())) {
            throw ApiException.wrongPassword();
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 72) {
            throw ApiException.validation("newPassword must be 8..72 characters");
        }
        if (newPassword.equals(currentPassword)) {
            throw ApiException.validation("newPassword must differ from current password");
        }
        user.changePasswordHash(passwordHasher.hash(newPassword));
        userRepository.save(user);
        sessionRepository.revokeAllActiveExcept(userId, currentSessionId, Instant.now());
        events.publishEvent(new PasswordChanged(userId));
    }

    /** Отозвать указанную сессию, только если она принадлежит текущему пользователю (иначе 404). */
    @Transactional
    public void revokeSession(UUID userId, UUID sessionId) {
        UserSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> ApiException.notFound("session"));
        if (!session.getUserId().equals(userId)) {
            throw ApiException.notFound("session");
        }
        session.revoke(Instant.now());
        sessionRepository.save(session);
    }

    private AuthResult issueTokens(User user, DeviceInfo device) {
        String plainRefresh = generateRefreshToken();
        UserSession session = UserSession.create(
                user.getId(),
                truncate(device.deviceName(), 128),
                truncate(device.userAgent(), 255),
                truncate(device.ipAddress(), 45),
                hashToken(plainRefresh),
                Instant.now().plusSeconds(refreshTokenTtlSeconds));
        session = sessionRepository.save(session);
        String accessToken = tokenPort.createAccessToken(user.getId(), user.getUsername(), session.getId(), user.getRole());
        return new AuthResult(user, accessToken, plainRefresh, tokenPort.accessTokenTtlSeconds(), session.getId());
    }

    private User promoteIfBootstrapAdmin(User user) {
        if (adminUsernames.contains(user.getUsername().toLowerCase(Locale.ROOT)) && user.getRole() != SystemRole.ADMIN) {
            user.setRole(SystemRole.ADMIN);
            return userRepository.save(user);
        }
        return user;
    }

    private String generateRefreshToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    static String hashToken(String plain) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(plain.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
