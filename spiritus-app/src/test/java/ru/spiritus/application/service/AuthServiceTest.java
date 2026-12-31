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

    AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(userRepository, sessionRepository, passwordHasher, tokenPort, chatService, 7, "");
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
