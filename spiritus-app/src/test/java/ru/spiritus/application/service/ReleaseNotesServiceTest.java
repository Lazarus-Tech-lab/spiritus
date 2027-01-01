package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ReleaseNoteDeliveryRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.User;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** #697: склейка пропущенных версий, первый отчёт, отписка, платформы. */
class ReleaseNotesServiceTest {
    private final UUID uid = UUID.randomUUID();
    private final Set<String> store = new HashSet<>();
    private SystemNotifier notifier;
    private User user;
    private ReleaseNotesService service;

    @BeforeEach
    void setUp() {
        ReleaseNotesCatalog catalog = new ReleaseNotesCatalog(Map.of(
                "1.9.0", "заметка 1.9", "1.10.0", "заметка 1.10", "1.11.0", "заметка 1.11", "1.13.0", "заметка 1.13"));
        ReleaseNoteDeliveryRepository repo = new ReleaseNoteDeliveryRepository() {
            public Set<String> deliveredVersions(UUID userId) { return new HashSet<>(store); }
            public java.util.List<String> claim(UUID userId, String platform,
                    java.util.function.Function<Set<String>, java.util.List<String>> selector, Instant now) {
                java.util.List<String> todo = selector.apply(new HashSet<>(store));
                store.addAll(todo);
                return todo;
            }
            public void deleteAll(UUID userId, String platform, Collection<String> versions) { store.removeAll(versions); }
        };
        UserRepository users = mock(UserRepository.class);
        user = User.create("rn" + uid.toString().substring(0, 6), "U", "hash");
        when(users.findById(uid)).thenReturn(Optional.of(user));
        notifier = mock(SystemNotifier.class);
        service = new ReleaseNotesService(catalog, repo, users, notifier);
    }

    private String sent() {
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(notifier).send(eq(uid), text.capture(), any());
        return text.getValue();
    }

    @Test
    void notesBetweenGluesRangeNewestFirst() {
        assertEquals("Версия 1.11.0\nзаметка 1.11\n\nВерсия 1.10.0\nзаметка 1.10", service.notesBetween("1.9.0", "1.12.0"));
        assertEquals("заметка 1.13", service.notesBetween("1.11.0", "1.13.0"));
        assertNull(service.notesBetween("1.13.0", "1.14.0"));
        assertThrows(ApiException.class, () -> service.notesBetween("x", "1.14.0"));
    }

    @Test
    void firstReportSendsOnlyCurrentVersion() {
        service.reportVersion(uid, "android", "1.11.0");
        assertEquals("Что нового в 1.11.0\n\nзаметка 1.11", sent());
    }

    @Test
    void firstReportWithoutNotesForCurrentSendsNothing() {
        service.reportVersion(uid, "android", "1.12.0");
        verifyNoInteractions(notifier);
    }

    @Test
    void mergesMissedVersionsNewestFirstAndSkipsVersionsWithoutFile() {
        store.add("1.9.0");
        service.reportVersion(uid, "android", "1.12.5");
        String t = sent();
        assertTrue(t.startsWith("Что нового в 1.11.0"), t);
        assertTrue(t.indexOf("заметка 1.11") < t.indexOf("заметка 1.10"), t);
        assertFalse(t.contains("заметка 1.9"), t);
        assertFalse(t.contains("заметка 1.13"), "версия новее текущей не шлётся");
        assertTrue(store.containsAll(Set.of("1.10.0", "1.11.0")));
    }

    @Test
    void repeatedReportDoesNotDuplicate() {
        service.reportVersion(uid, "android", "1.11.0");
        service.reportVersion(uid, "android", "1.11.0");
        verify(notifier, times(1)).send(eq(uid), any(), any());
    }

    @Test
    void optedOutRecordsButDoesNotSend() {
        user.withReleaseNotesOptout(true);
        service.reportVersion(uid, "android", "1.11.0");
        verifyNoInteractions(notifier);
        assertTrue(store.contains("1.11.0"));
        user.withReleaseNotesOptout(false);
        service.reportVersion(uid, "android", "1.11.0");
        verifyNoInteractions(notifier);
    }

    @Test
    void webUsesNewestCatalogVersion() {
        service.reportVersion(uid, "web", "0.0.1");
        assertTrue(sent().startsWith("Что нового в 1.13.0"));
        service.reportVersion(uid, "android", "1.13.0");
        verify(notifier, times(1)).send(eq(uid), any(), any());
    }

    @Test
    void sendFailureIsNotRecordedAndNotThrown() {
        when(notifier.send(eq(uid), any(), any())).thenThrow(new IllegalStateException("boom"));
        assertDoesNotThrow(() -> service.reportVersion(uid, "android", "1.11.0"));
        assertTrue(store.isEmpty());
    }

    @Test
    void rejectsBadInput() {
        assertThrows(ApiException.class, () -> service.reportVersion(uid, "ios", "1.0"));
        assertThrows(ApiException.class, () -> service.reportVersion(uid, "android", "1.0-beta"));
        assertThrows(ApiException.class, () -> service.reportVersion(uid, "android", null));
    }
}
