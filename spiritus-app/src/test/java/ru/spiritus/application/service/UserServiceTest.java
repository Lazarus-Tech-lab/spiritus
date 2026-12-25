package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.ChatEvent;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.MessageEventPublisher;
import ru.spiritus.application.port.out.PresencePort;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.User;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    @Mock UserRepository userRepository;
    @Mock PresencePort presencePort;
    @Mock FileStorage fileStorage;
    @Mock SystemSettingRepository settingsRepository;
    @Mock ChatRepository chatRepository;
    @Mock MessageEventPublisher eventPublisher;
    @Mock ru.spiritus.application.port.out.UserPhotoRepository photoRepository;

    UserService service;
    UUID aliceId = UUID.randomUUID();
    User alice;

    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, presencePort, fileStorage, settingsRepository, chatRepository, eventPublisher, photoRepository);
        // #313: присутствие пачкой и счётчики папок — через одиночные заглушки
        org.mockito.Mockito.lenient().when(presencePort.onlineAmong(org.mockito.ArgumentMatchers.any())).thenCallRealMethod();
        org.mockito.Mockito.lenient().when(userRepository.countChatsByFolder(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenCallRealMethod();
        alice = User.create("alice", "Alice", "hash");
        // выравниваем id для предсказуемости моков
        alice = new User(aliceId, "alice", "Alice", "hash", ru.spiritus.domain.SystemRole.USER, null, null, null, alice.getCreatedAt(), alice.getUpdatedAt());
        lenient().when(userRepository.findById(aliceId)).thenReturn(Optional.of(alice));
        lenient().when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    void statusTextTrimmedAndEmptyClears() {
        User updated = service.updateProfile(aliceId, null, "  hello status  ");
        assertEquals("hello status", updated.getStatusText());
        User cleared = service.updateProfile(aliceId, null, "   ");
        assertNull(cleared.getStatusText());
    }

    @Test
    void statusTextMarkupControlAndTooLongAreValidation() {
        ApiException html = assertThrows(ApiException.class,
                () -> service.updateProfile(aliceId, null, "<b>hi</b>"));
        assertEquals("err_validation", html.getCode());
        ApiException ctrl = assertThrows(ApiException.class,
                () -> service.updateProfile(aliceId, null, "hi\nthere"));
        assertEquals("err_validation", ctrl.getCode());
        ApiException tooLong = assertThrows(ApiException.class,
                () -> service.updateProfile(aliceId, null, "x".repeat(256)));
        assertEquals("err_validation", tooLong.getCode());
    }

    @Test
    void blankDisplayNameIsValidation() {
        ApiException ex = assertThrows(ApiException.class,
                () -> service.updateProfile(aliceId, "  ", null));
        assertEquals("err_validation", ex.getCode());
    }

    @Test
    void avatarTypeAndSizeValidatedAndKeyPrefixed() {
        ApiException type = assertThrows(ApiException.class, () -> service.setAvatar(
                aliceId, "text/plain", 10, new ByteArrayInputStream(new byte[0])));
        assertEquals("err_validation", type.getCode());

        ApiException size = assertThrows(ApiException.class, () -> service.setAvatar(
                aliceId, "image/png", 11L * 1024 * 1024, new ByteArrayInputStream(new byte[0])));
        assertEquals("err_payload_too_large", size.getCode());
        assertEquals(413, size.getHttpStatus());

        User saved = service.setAvatar(aliceId, "image/png", 4,
                new ByteArrayInputStream("data".getBytes(StandardCharsets.UTF_8)));
        assertNotNull(saved.getAvatarStorageKey());
        assertTrue(saved.getAvatarStorageKey().startsWith("avatars/"));
        assertTrue(saved.getAvatarStorageKey().endsWith(".png"));
        verify(fileStorage).put(startsWith("avatars/"), any(), eq(4L));
    }

    @Test
    void animatedGifAvatarIsAcceptedAndKeepsGifExtension() {
        // #173: GIF-аватарка сохраняется как есть (анимация не теряется).
        User saved = service.setAvatar(aliceId, "image/gif", 4,
                new ByteArrayInputStream("GIF8".getBytes(StandardCharsets.UTF_8)));
        assertTrue(saved.getAvatarStorageKey().endsWith(".gif"));
        assertEquals("image/gif", UserService.contentTypeOf(saved.getAvatarStorageKey()));
    }

    @Test
    void deleteAvatarClearsKeyAndDeletesOldFile() {
        alice.setAvatarStorageKey("avatars/old.jpg");
        User saved = service.deleteAvatar(aliceId);
        assertNull(saved.getAvatarStorageKey());
        verify(fileStorage).delete("avatars/old.jpg");
    }

    @Test
    void profileAvatarAndFolderChangesPublishUserUpdated() {
        // #48: свой профиль/аватарка/папки — user.updated (actorId = сам пользователь, chatId = null).
        service.updateProfile(aliceId, "Alice Cooper", null);
        service.setAvatar(aliceId, "image/png", 4,
                new ByteArrayInputStream("data".getBytes(StandardCharsets.UTF_8)));
        var captor = ArgumentCaptor.forClass(ChatEvent.class);
        verify(eventPublisher, atLeast(2)).publishChatEvent(captor.capture());
        for (ChatEvent e : captor.getAllValues()) {
            assertEquals(ChatEvent.USER_UPDATED, e.type());
            assertEquals(aliceId, e.actorId());
            assertNull(e.chatId());
        }

        // Без изменений (оба поля null) события нет; удаление отсутствующей аватарки — тоже.
        clearInvocations(eventPublisher);
        service.updateProfile(aliceId, null, null);
        verify(eventPublisher, never()).publishChatEvent(any());
        alice.clearAvatar();
        service.deleteAvatar(aliceId);
        verify(eventPublisher, never()).publishChatEvent(any());
    }

    @Test
    void publicAvatar404WhenNone() {
        ApiException ex = assertThrows(ApiException.class, () -> service.getPublicAvatar(aliceId));
        assertEquals("err_not_found", ex.getCode());
        assertEquals(404, ex.getHttpStatus());
    }

    @Test
    void clearPresenceDeletesKeyAndWritesLastSeen() {
        assertNull(alice.getLastSeenAt());
        service.clearPresence(aliceId);
        verify(presencePort).delete(aliceId);
        verify(userRepository).save(alice);
        assertNotNull(alice.getLastSeenAt());
    }

    @Test
    void searchStripsAtSignExcludesSelfAndRequiresOneChar() {
        User other = new User(UUID.randomUUID(), "alina", "Alina", "hash", ru.spiritus.domain.SystemRole.USER, null, "online now", null,
                alice.getCreatedAt(), alice.getUpdatedAt());
        when(userRepository.searchByPrefix("ali", aliceId, 20)).thenReturn(List.of(other));
        when(presencePort.isOnline(other.getId())).thenReturn(true);

        var results = service.searchByNickname(aliceId, "@Ali");
        assertEquals(1, results.size());
        assertEquals("alina", results.get(0).user().getUsername());
        assertTrue(results.get(0).online());

        ApiException ex = assertThrows(ApiException.class, () -> service.searchByNickname(aliceId, "@"));
        assertEquals("err_validation", ex.getCode());
    }

    /** #573: user.updated — только при смене трека и при снятии существующего; продление тихое. */
    @Test
    void nowPlayingPublishesUserUpdatedOnlyOnChange() {
        when(presencePort.musicAmong(any())).thenReturn(java.util.Map.of());
        service.setNowPlaying(aliceId, "Muse", "Uprising");
        verify(eventPublisher, times(1)).publishChatEvent(any());

        clearInvocations(eventPublisher);
        when(presencePort.musicAmong(any())).thenReturn(java.util.Map.of(aliceId, "Muse — Uprising"));
        service.setNowPlaying(aliceId, "Muse", "Uprising"); // продление
        verify(eventPublisher, never()).publishChatEvent(any());

        service.setNowPlaying(aliceId, "Muse", "Hysteria"); // смена трека
        verify(eventPublisher, times(1)).publishChatEvent(any());

        clearInvocations(eventPublisher);
        service.clearNowPlaying(aliceId); // снятие существующего
        verify(eventPublisher, times(1)).publishChatEvent(any());

        clearInvocations(eventPublisher);
        when(presencePort.musicAmong(any())).thenReturn(java.util.Map.of());
        service.clearNowPlaying(aliceId); // снимать нечего
        verify(eventPublisher, never()).publishChatEvent(any());
    }
}
