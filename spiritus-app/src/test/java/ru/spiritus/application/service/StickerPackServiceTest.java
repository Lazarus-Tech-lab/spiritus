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
        verify(ffmpeg, never()).imageToWebp(any(), anyInt());
    }

    @Test
    void acceptsPngWebpAndGifBySignature() {
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] webp = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0};
        assertTrue(StickerPackService.isSupportedImage(png, "image/png"));
        assertTrue(StickerPackService.isSupportedImage(webp, "image/webp"));
        // сигнатура важнее заявленного типа: старый клиент мог отправить webp с png-именем
        assertTrue(StickerPackService.isSupportedImage(webp, "image/png"));
        assertTrue(StickerPackService.isSupportedImage(png, null));
        // GIF — анимированные стикеры: принимаем и по сигнатуре, и по заявленному типу
        assertTrue(StickerPackService.isSupportedImage(gif, "image/gif"));
        assertTrue(StickerPackService.isSupportedImage(gif, null));
        assertTrue(StickerPackService.isSupportedImage(new byte[32], "image/gif"));
        // WebM — видеостикеры: по сигнатуре EBML и по заявленному типу
        byte[] webm = new byte[32];
        webm[0] = 0x1A; webm[1] = 0x45; webm[2] = (byte) 0xDF; webm[3] = (byte) 0xA3;
        assertTrue(StickerPackService.isSupportedImage(webm, null));
        assertTrue(StickerPackService.isSupportedImage(new byte[32], "video/webm"));
    }

    @Test
    void rejectsOtherImageFormats() {
        assertFalse(StickerPackService.isSupportedImage(new byte[32], "image/jpeg"));
        assertFalse(StickerPackService.isSupportedImage(new byte[32], "video/mp4"));
        assertFalse(StickerPackService.isSupportedImage(null, null));
    }

    @Test
    void gifUploadIsConvertedToWebp() {
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        when(ffmpeg.imageToWebp(gif, 512)).thenReturn(new FfmpegPort.Converted(webp, "image/webp"));
        when(repository.countStickersByPackId(pack.getId())).thenReturn(0L);
        when(repository.saveSticker(any())).thenAnswer(inv -> inv.getArgument(0));

        Sticker sticker = service.addSticker(owner, pack.getId(), gif, "image/gif", null, null);

        // на выходе всегда картинка WebP (в т.ч. у GIF входа — анимированный WebP)
        assertEquals("image/webp", sticker.getContentType());
        assertTrue(sticker.getStorageKey().endsWith(".webp"));
        assertEquals(512, sticker.getWidth());
        verify(fileStorage).put(eq(sticker.getStorageKey()), any(), anyLong());
    }

    @Test
    void emojiPackConvertsTo160AndRequiresNameAndEmojis() {
        StickerPack ep = new StickerPack(UUID.randomUUID(), owner, "E", null, null, true, Instant.now(), Instant.now(), null)
                .withKind(StickerPack.EMOJI);
        lenient().when(repository.findPackById(ep.getId())).thenReturn(Optional.of(ep));
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        // без name / без emojis — 400, ffmpeg не вызывается
        assertThrows(ApiException.class, () -> service.addSticker(owner, ep.getId(), gif, "image/gif",
                null, null, null, java.util.List.of("😀"), null));
        assertThrows(ApiException.class, () -> service.addSticker(owner, ep.getId(), gif, "image/gif",
                null, null, "smile", null, null));
        verify(ffmpeg, never()).imageToWebp(any(), anyInt());

        when(ffmpeg.imageToWebp(gif, 160)).thenReturn(new FfmpegPort.Converted(webp, "image/webp"));
        when(repository.countStickersByPackId(ep.getId())).thenReturn(0L);
        when(repository.saveSticker(any())).thenAnswer(inv -> inv.getArgument(0));
        Sticker s = service.addSticker(owner, ep.getId(), gif, "image/gif", null, null,
                "smile", java.util.List.of("😀"), null);
        assertEquals(160, s.getWidth());
        assertEquals(160, s.getHeight());
        verify(ffmpeg).imageToWebp(gif, 160);
    }

    @Test
    void resolveStickerRequiresInstallOrOwnership() {
        Sticker sticker = new Sticker(UUID.randomUUID(), pack.getId(), "stickers/x.webp", "image/webp", 10, 512, 512, null, 0, Instant.now(), null);
        when(repository.findStickerById(sticker.getId())).thenReturn(Optional.of(sticker));
        when(repository.findUserPack(other, pack.getId())).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class,
                () -> service.resolveStickerForSending(other, sticker.getId()));
        assertEquals("err_forbidden", ex.getCode());
    }

    @Test
    void stickerNameValidator() {
        StickerPackService.validateName("ok_Имя1");
        for (String bad : new String[]{"a", "has space", "x".repeat(33), "dash-name", ""}) {
            assertThrows(ApiException.class, () -> StickerPackService.validateName(bad), bad);
        }
        assertEquals(java.util.List.of("Cat", "dog"),
                StickerPackService.validateKeywords(java.util.List.of("Cat", "cat", "dog")));
    }

    @Test
    void privatePackInvisibleToStranger() {
        StickerPack priv = new StickerPack(UUID.randomUUID(), owner, "Priv", null, null, false, Instant.now(), Instant.now(), null);
        when(repository.findPackById(priv.getId())).thenReturn(Optional.of(priv));
        when(repository.findUserPack(other, priv.getId())).thenReturn(Optional.empty());
        ApiException ex = assertThrows(ApiException.class, () -> service.installPack(other, priv.getId()));
        assertEquals("err_not_found", ex.getCode());
    }

    private Sticker st(int order) {
        return new Sticker(UUID.randomUUID(), pack.getId(), "stickers/" + order + ".webp", "image/webp", 10, 512, 512,
                null, order, Instant.now(), null);
    }

    @Test
    void addStickerSortOrderIsMaxPlusOne() {
        byte[] gif = {'G', 'I', 'F', '8', '9', 'a', 1, 0, 1, 0, (byte) 0x80, 0, 0};
        byte[] webp = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        when(repository.findStickersByPackId(pack.getId())).thenReturn(java.util.List.of(st(0), st(5)));
        when(repository.countStickersByPackId(pack.getId())).thenReturn(2L);
        when(ffmpeg.imageToWebp(gif, 512)).thenReturn(new FfmpegPort.Converted(webp, "image/webp"));
        when(repository.saveSticker(any())).thenAnswer(inv -> inv.getArgument(0));
        assertEquals(6, service.addSticker(owner, pack.getId(), gif, "image/gif", null, null).getSortOrder());
    }

    @Test
    void reorderStickersValidatesAndKeepsTail() {
        Sticker a = st(0), b = st(1), c = st(2);
        when(repository.findStickersByPackId(pack.getId())).thenReturn(java.util.List.of(a, b, c));
        service.reorderStickers(owner, pack.getId(), java.util.List.of(c.getId()));
        assertEquals(0, c.getSortOrder());
        assertEquals(1, a.getSortOrder());
        assertEquals(2, b.getSortOrder());
        verify(repository).saveStickers(java.util.List.of(c, a, b));

        assertThrows(ApiException.class, () -> service.reorderStickers(owner, pack.getId(),
                java.util.List.of(a.getId(), a.getId())));
        assertThrows(ApiException.class, () -> service.reorderStickers(owner, pack.getId(),
                java.util.List.of(UUID.randomUUID())));
        assertEquals("err_forbidden", assertThrows(ApiException.class,
                () -> service.reorderStickers(other, pack.getId(), java.util.List.of(a.getId()))).getCode());
    }

    @Test
    void replaceStickerImageBumpsRevAndKeepsOldFile() {
        Sticker s = st(0);
        String oldKey = s.getStorageKey();
        byte[] png = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] webp = {'R', 'I', 'F', 'F', 0x24, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P', '8', ' '};
        when(repository.findStickerById(s.getId())).thenReturn(Optional.of(s));
        when(ffmpeg.imageToWebp(png, 512)).thenReturn(new FfmpegPort.Converted(webp, "image/webp"));
        when(repository.saveSticker(any())).thenAnswer(inv -> inv.getArgument(0));

        Sticker r = service.replaceStickerImage(owner, pack.getId(), s.getId(), png, "image/png");

        assertEquals(1, r.getRev());
        assertNotEquals(oldKey, r.getStorageKey());
        verify(fileStorage).put(eq(r.getStorageKey()), any(), anyLong());
        verify(fileStorage, never()).delete(any());
        assertThrows(ApiException.class, () -> service.replaceStickerImage(other, pack.getId(), s.getId(), png, "image/png"));
    }
}
