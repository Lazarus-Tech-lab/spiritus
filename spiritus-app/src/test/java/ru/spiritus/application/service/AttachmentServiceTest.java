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

    @BeforeEach
    void setUp() {
        service = new AttachmentService(attachmentRepository, fileStorage, chatRepository, messageRepository, settingsRepository, mediaEventPublisher);
    }

    @Test
    void oversizeFileIsPayloadTooLarge() {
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
}
