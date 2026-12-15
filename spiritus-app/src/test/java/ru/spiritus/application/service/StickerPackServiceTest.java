package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.FfmpegPort;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.StickerPackRepository;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.domain.Sticker;
import ru.spiritus.domain.StickerPack;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StickerPackServiceTest {
    @Mock StickerPackRepository repository;
    @Mock FfmpegPort ffmpeg;
    @Mock FileStorage fileStorage;
    @Mock SystemSettingRepository settingsRepository;

    StickerPackService service;
    UUID owner = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    StickerPack pack;

    @BeforeEach
    void setUp() {
        service = new StickerPackService(repository, ffmpeg, fileStorage, settingsRepository);
        pack = new StickerPack(UUID.randomUUID(), owner, "Cats", null, null, true, Instant.now(), Instant.now(), null);
        lenient().when(repository.findPackById(pack.getId())).thenReturn(Optional.of(pack));
    }

    @Test
    void packLimit120CheckedBeforeConversion() {
        when(repository.countStickersByPackId(pack.getId())).thenReturn(120L);
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        ApiException ex = assertThrows(ApiException.class,
                () -> service.addSticker(owner, pack.getId(), png, "image/png", null, null));
        assertEquals("err_validation", ex.getCode());
        verify(ffmpeg, never()).pngToWebm(any());
    }

    @Test
    void resolveStickerRequiresInstallOrOwnership() {
        Sticker sticker = new Sticker(UUID.randomUUID(), pack.getId(), "stickers/x.webm", "video/webm", 10, 512, 512, null, 0, Instant.now(), null);
        when(repository.findStickerById(sticker.getId())).thenReturn(Optional.of(sticker));
        when(repository.findUserPack(other, pack.getId())).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class,
                () -> service.resolveStickerForSending(other, sticker.getId()));
        assertEquals("err_forbidden", ex.getCode());
    }

    @Test
    void privatePackInvisibleToStranger() {
        StickerPack priv = new StickerPack(UUID.randomUUID(), owner, "Priv", null, null, false, Instant.now(), Instant.now(), null);
        when(repository.findPackById(priv.getId())).thenReturn(Optional.of(priv));
        when(repository.findUserPack(other, priv.getId())).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> service.installPack(other, priv.getId()));
        assertEquals("err_not_found", ex.getCode());
    }
}
