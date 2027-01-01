package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.PasswordHasherPort;
import ru.spiritus.application.port.out.TokenPort;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.application.port.out.UserSessionRepository;
import ru.spiritus.domain.SystemRole;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserSession;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock UserRepository userRepository;
    @Mock UserSessionRepository sessionRepository;
    @Mock PasswordHasherPort passwordHasher;
    @Mock TokenPort tokenPort;
    @Mock ChatService chatService;
    @Mock org.springframework.context.ApplicationEventPublisher events;

    AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(userRepository, sessionRepository, passwordHasher, tokenPort, chatService, 7, "", events);
        lenient().when(tokenPort.createAccessToken(any(), anyString(), any(), any())).thenReturn("access.jwt");
        lenient().when(tokenPort.accessTokenTtlSeconds()).thenReturn(900L);
        lenient().when(passwordHasher.hash(anyString())).thenReturn("bcrypt-hash");
    }

    @Test
    void registerRejectsBotSuffix() {
        for (String name : new String[]{"newsbot", "NewsBOT", " helperBot "}) {
            ApiException ex = assertThrows(ApiException.class,
                    () -> service.register(new AuthService.RegisterCommand(name, "X", "password123", null, null, null)));
            assertEquals(400, ex.getHttpStatus());
            assertEquals("username ending with \"bot\" is reserved for bots", ex.getMessage());
        }
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerConflictWhenUsernameTaken() {
        when(userRepository.existsByUsername("alice")).thenReturn(true);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(new AuthService.RegisterCommand("alice", "Alice", "password123", null, null, null)));
        assertEquals("err_conflict", ex.getCode());
        assertEquals(409, ex.getHttpStatus());
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerSavesOnlyHashCreatesSelfChatAndSession() {
        when(userRepository.existsByUsername("alice")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));
        var result = service.register(new AuthService.RegisterCommand("alice", "Alice", "password123", "phone", "UA", "1.2.3.4"));
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, atLeastOnce()).save(captor.capture());
        assertEquals("bcrypt-hash", captor.getValue().getPasswordHash());
        assertEquals("access.jwt", result.accessToken());
        assertNotNull(result.refreshToken());
        assertNotNull(result.sessionId());
        verify(chatService).createSelfChat(result.user().getId());
        verify(sessionRepository).save(any(UserSession.class));
    }

    private User cpUser() {
        User user = new User(UUID.randomUUID(), "alice", "Alice", "hash", SystemRole.USER, null, null, null, Instant.now(), Instant.now());
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        return user;
    }

    @Test
    void changePasswordWrongCurrentIs400WrongPassword() {
        User user = cpUser();
        when(passwordHasher.matches("bad", "hash")).thenReturn(false);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.changePassword(user.getId(), UUID.randomUUID(), "bad", "newpassword1"));
        assertEquals(400, ex.getHttpStatus());
        assertEquals("err_wrong_password", ex.getCode());
        verify(userRepository, never()).save(any());
        verify(sessionRepository, never()).revokeAllActiveExcept(any(), any(), any());
    }

    @Test
    void changePasswordRejectsShortLongAndSame() {
        User user = cpUser();
        when(passwordHasher.matches("password123", "hash")).thenReturn(true);
        for (String bad : new String[]{"short", "x".repeat(73), "password123"}) {
            ApiException ex = assertThrows(ApiException.class,
                    () -> service.changePassword(user.getId(), UUID.randomUUID(), "password123", bad));
            assertEquals("err_validation", ex.getCode());
        }
        verify(userRepository, never()).save(any());
    }

    @Test
    void changePasswordSuccessRevokesOthersAndPublishesOnlyPasswordChanged() {
        User user = cpUser();
        UUID sid = UUID.randomUUID();
        when(passwordHasher.matches("password123", "hash")).thenReturn(true);
        service.changePassword(user.getId(), sid, "password123", "newpassword1");
        assertEquals("bcrypt-hash", user.getPasswordHash());
        verify(userRepository).save(user);
        verify(sessionRepository).revokeAllActiveExcept(eq(user.getId()), eq(sid), any(Instant.class));
        verify(events).publishEvent(new ru.spiritus.application.event.PasswordChanged(user.getId()));
        verify(events, never()).publishEvent(any(ru.spiritus.application.event.AllSessionsRevoked.class));
    }

    @Test
    void loginBadPasswordIsUnauthorized() {
        User user = new User(UUID.randomUUID(), "alice", "Alice", "hash", SystemRole.USER, null, null, null, Instant.now(), Instant.now());
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(passwordHasher.matches("wrong", "hash")).thenReturn(false);
        ApiException ex = assertThrows(ApiException.class,
                () -> service.login(new AuthService.LoginCommand("alice", "wrong", null, null, null)));
        assertEquals("err_unauthorized", ex.getCode());
        assertEquals(401, ex.getHttpStatus());
    }

    @Test
    void loginPublishesNewSessionEventOnlyThere() {
        when(userRepository.existsByUsername("alice")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(sessionRepository.save(any(UserSession.class))).thenAnswer(inv -> inv.getArgument(0));
        service.register(new AuthService.RegisterCommand("alice", "Alice", "password123", "phone", "UA", "1.2.3.4"));
        verify(events, never()).publishEvent(any(ru.spiritus.application.event.NewSessionCreated.class));

        User user = new User(UUID.randomUUID(), "alice", "Alice", "hash", SystemRole.USER, null, null, null, Instant.now(), Instant.now());
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(passwordHasher.matches("password123", "hash")).thenReturn(true);
        var result = service.login(new AuthService.LoginCommand("alice", "password123", "phone", "UA", "1.2.3.4"));
        ArgumentCaptor<ru.spiritus.application.event.NewSessionCreated> cap =
                ArgumentCaptor.forClass(ru.spiritus.application.event.NewSessionCreated.class);
        verify(events).publishEvent(cap.capture());
        assertEquals(result.sessionId(), cap.getValue().sessionId());
        assertEquals(user.getId(), cap.getValue().userId());
        assertEquals("1.2.3.4", cap.getValue().ipAddress());
    }

    @Test
    void registerRejectsSystemUsernameAndLoginRejectsSystemKind() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(new AuthService.RegisterCommand("Spiritus", "X", "password123", null, null, null)));
        assertEquals(400, ex.getHttpStatus());
        User sys = new User(ru.spiritus.domain.SystemAccount.ID, "spiritus", "Spiritus", "!", SystemRole.USER,
                null, null, null, Instant.now(), Instant.now()).withKind(ru.spiritus.domain.UserKind.SYSTEM);
        when(userRepository.findByUsername("spiritus")).thenReturn(Optional.of(sys));
        when(passwordHasher.matches("!", "!")).thenReturn(true);
        ApiException login = assertThrows(ApiException.class,
                () -> service.login(new AuthService.LoginCommand("spiritus", "!", null, null, null)));
        assertEquals(401, login.getHttpStatus());
        verify(sessionRepository, never()).save(any());
    }

    @Test
    void refreshReuseRevokesAllUserSessions() {
        UUID userId = UUID.randomUUID();
        UserSession revoked = new UserSession(UUID.randomUUID(), userId, null, null, null,
                AuthService.hashToken("old-plain"), Instant.now(), Instant.now().plusSeconds(3600), Instant.now(), Instant.now());
        when(sessionRepository.findByRefreshTokenHash(AuthService.hashToken("old-plain"))).thenReturn(Optional.of(revoked));
        ApiException ex = assertThrows(ApiException.class, () -> service.refresh("old-plain"));
        assertEquals("err_unauthorized", ex.getCode());
        verify(sessionRepository).revokeAllActive(eq(userId), any(Instant.class));
    }
}
