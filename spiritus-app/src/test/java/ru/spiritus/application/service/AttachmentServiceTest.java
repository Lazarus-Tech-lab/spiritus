package ru.spiritus.application.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.MediaEventPublisher;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.SystemSetting;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AttachmentServiceTest {
    @Mock AttachmentRepository attachmentRepository;
    @Mock FileStorage fileStorage;
    @Mock ChatRepository chatRepository;
    @Mock MessageRepository messageRepository;
    @Mock SystemSettingRepository settingsRepository;
    @Mock MediaEventPublisher mediaEventPublisher;

    AttachmentService service;
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();

    @org.mockito.Mock ru.spiritus.application.port.out.UploadSessionRepository uploadSessionRepository;

    @BeforeEach
    void setUp() {
        service = new AttachmentService(attachmentRepository, fileStorage, chatRepository, messageRepository, settingsRepository, mediaEventPublisher,
                uploadSessionRepository, System.getProperty("java.io.tmpdir") + "/spiritus-test-uploads");
    }

    @Test
    void oversizeFileIsPayloadTooLarge() {
        // Лимит берётся из настройки платформы — здесь фиксируем 10 МБ, чтобы тест
        // не зависел от DEFAULT_MAX_UPLOAD_SIZE_MB (сейчас 4096).
        when(settingsRepository.findByKey(SystemSetting.PLATFORM_KEY))
                .thenReturn(Optional.of(new SystemSetting(UUID.randomUUID(), SystemSetting.PLATFORM_KEY, 10, null, null)));
        ApiException ex = assertThrows(ApiException.class, () -> service.upload(
                alice, "big.png", "image/png", 11L * 1024 * 1024, null, null, null,
                new ByteArrayInputStream(new byte[0])));
        assertEquals("err_payload_too_large", ex.getCode());
        assertEquals(413, ex.getHttpStatus());
    }

    @Test
    void unsupportedKindIsValidation() {
        ApiException ex = assertThrows(ApiException.class, () -> service.upload(
                alice, "app.exe", "application/x-msdownload", 10, "WRONG", null, null,
                new ByteArrayInputStream("x".getBytes(StandardCharsets.UTF_8))));
        assertEquals("err_validation", ex.getCode());
    }

    @Test
    void claimByOtherUserIsForbidden() {
        Attachment attachment = Attachment.createUnattached(bob, ru.spiritus.domain.AttachmentKind.DOCUMENT, "f.txt", "text/plain", 1, null, "key");
        when(attachmentRepository.findById(attachment.getId())).thenReturn(Optional.of(attachment));
        ApiException ex = assertThrows(ApiException.class,
                () -> service.claimForMessage(alice, UUID.randomUUID(), java.util.List.of(attachment.getId())));
        assertEquals("err_forbidden", ex.getCode());
        verify(attachmentRepository, never()).save(any());
    }

    @Test
    void chunkedUploadAssemblesFileAndCreatesAttachment() {
        UUID uploader = UUID.randomUUID();
        org.mockito.Mockito.lenient().when(settingsRepository.findByKey(any())).thenReturn(java.util.Optional.empty());
        when(uploadSessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attachmentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var session = service.startUpload(uploader, "big.mp4", "video/mp4", 8, "VIDEO_MESSAGE", 3, null);
        when(uploadSessionRepository.findById(session.getId())).thenReturn(java.util.Optional.of(session));

        service.appendChunk(uploader, session.getId(), 0, new byte[]{1, 2, 3});
        service.appendChunk(uploader, session.getId(), 3, new byte[]{4, 5, 6, 7, 8});
        var att = service.completeUpload(uploader, session.getId());

        assertEquals(8L, att.getSizeBytes());
        verify(fileStorage).put(startsWith("attachments/"), any(), eq(8L));
        verify(mediaEventPublisher).enqueueProcessing(att);
    }

    /** #421: кусок записан, а receivedSize в БД не сдвинулся (рестарт/откат) — повтор того же куска не дублирует данные. */
    @Test
    void repeatedChunkAfterLostCommitDoesNotDuplicate() throws Exception {
        UUID uploader = UUID.randomUUID();
        org.mockito.Mockito.lenient().when(settingsRepository.findByKey(any())).thenReturn(java.util.Optional.empty());
        when(uploadSessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(attachmentRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var session = service.startUpload(uploader, "note.mp4", "video/mp4", 6, "VIDEO_MESSAGE", 3, null);
        when(uploadSessionRepository.findById(session.getId())).thenReturn(java.util.Optional.of(session));
        java.nio.file.Path temp = java.nio.file.Path.of(System.getProperty("java.io.tmpdir") + "/spiritus-test-uploads").resolve(session.getTempFile());
        java.nio.file.Files.createDirectories(temp.getParent());
        // первая попытка дописала кусок в файл, но до сохранения сессии не дошла
        java.nio.file.Files.write(temp, new byte[]{1, 2, 3});

        service.appendChunk(uploader, session.getId(), 0, new byte[]{1, 2, 3});
        service.appendChunk(uploader, session.getId(), 3, new byte[]{4, 5, 6});
        assertArrayEquals(new byte[]{1, 2, 3, 4, 5, 6}, java.nio.file.Files.readAllBytes(temp));

        var captured = org.mockito.ArgumentCaptor.forClass(java.io.InputStream.class);
        service.completeUpload(uploader, session.getId());
        verify(fileStorage).put(startsWith("attachments/"), captured.capture(), eq(6L));
    }

    /** #421: кусок больше объявленного остатка отклоняется до записи — файл не портится. */
    @Test
    void oversizeChunkRejectedBeforeWrite() throws Exception {
        UUID uploader = UUID.randomUUID();
        when(uploadSessionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var session = service.startUpload(uploader, "note.mp4", "video/mp4", 4, "VIDEO_MESSAGE", 3, null);
        when(uploadSessionRepository.findById(session.getId())).thenReturn(java.util.Optional.of(session));
        service.appendChunk(uploader, session.getId(), 0, new byte[]{1, 2});
        ApiException ex = assertThrows(ApiException.class, () -> service.appendChunk(uploader, session.getId(), 2, new byte[]{3, 4, 5}));
        assertEquals("err_validation", ex.getCode());
        java.nio.file.Path temp = java.nio.file.Path.of(System.getProperty("java.io.tmpdir") + "/spiritus-test-uploads").resolve(session.getTempFile());
        assertArrayEquals(new byte[]{1, 2}, java.nio.file.Files.readAllBytes(temp));
    }
}
