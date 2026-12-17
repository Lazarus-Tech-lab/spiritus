package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.PushRegistrationRepository;
import ru.spiritus.domain.PushRegistration;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PushServiceTest {
    @Mock PushRegistrationRepository repository;

    PushService service;
    UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new PushService(repository);
    }

    @Test
    void registerSavesValidatedEndpoint() {
        when(repository.findByUserIdAndEndpoint(userId, "https://ntfy.sh/spiritus-abc")).thenReturn(Optional.empty());
        when(repository.countByUserId(userId)).thenReturn(0L);
        when(repository.save(any(PushRegistration.class))).thenAnswer(inv -> inv.getArgument(0));

        PushRegistration saved = service.register(userId, "  https://ntfy.sh/spiritus-abc  ", "io.ndefja.ntfy");

        ArgumentCaptor<PushRegistration> captor = ArgumentCaptor.forClass(PushRegistration.class);
        verify(repository).save(captor.capture());
        assertEquals(userId, saved.getUserId());
        assertEquals("https://ntfy.sh/spiritus-abc", saved.getEndpoint());
        assertEquals("io.ndefja.ntfy", saved.getDistributor());
        assertNotNull(saved.getId());
        assertNotNull(saved.getCreatedAt());
    }

    @Test
    void registerIsIdempotentForSameEndpoint() {
        PushRegistration existing = PushRegistration.create(userId, "https://ntfy.sh/x", null);
        when(repository.findByUserIdAndEndpoint(userId, "https://ntfy.sh/x")).thenReturn(Optional.of(existing));

        PushRegistration result = service.register(userId, "https://ntfy.sh/x", "io.ndefja.ntfy");

        assertEquals(existing.getId(), result.getId());
        verify(repository, never()).save(any());
        verify(repository, never()).countByUserId(any());
    }

    @Test
    void registerRejectsLimitOfTen() {
        when(repository.findByUserIdAndEndpoint(eq(userId), anyString())).thenReturn(Optional.empty());
        when(repository.countByUserId(userId)).thenReturn(10L);

        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(userId, "https://ntfy.sh/eleventh", null));
        assertEquals("err_validation", ex.getCode());
        verify(repository, never()).save(any());
    }

    @Test
    void registerRejectsInvalidEndpoints() {
        for (String bad : new String[] {null, "", "   ", "not-a-url", "ftp://ntfy.sh/x", "/relative/path", "https://" + "a".repeat(500)}) {
            ApiException ex = assertThrows(ApiException.class, () -> service.register(userId, bad, null), "endpoint: " + bad);
            assertEquals("err_validation", ex.getCode());
        }
        verify(repository, never()).save(any());
    }

    @Test
    void registerRejectsTooLongDistributor() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.register(userId, "https://ntfy.sh/x", "d".repeat(129)));
        assertEquals("err_validation", ex.getCode());
    }

    @Test
    void deleteDelegatesToRepository() {
        UUID id = UUID.randomUUID();
        service.delete(userId, id);
        verify(repository).deleteByIdAndUserId(id, userId);
    }
}