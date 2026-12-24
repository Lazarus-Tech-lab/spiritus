package ru.spiritus.media.worker;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import ru.spiritus.media.domain.AttachmentKind;
import ru.spiritus.media.domain.ChatType;
import ru.spiritus.media.messaging.MediaTaskEvent;
import ru.spiritus.media.persistence.JpaAttachmentRepository;
import ru.spiritus.media.persistence.JpaChatRepository;
import ru.spiritus.media.persistence.JpaMessageRepository;
import ru.spiritus.media.persistence.entity.AttachmentJpaEntity;
import ru.spiritus.media.persistence.entity.ChatJpaEntity;
import ru.spiritus.media.persistence.entity.MessageJpaEntity;
import ru.spiritus.media.port.out.FfmpegMediaPort;
import ru.spiritus.media.port.out.FileStoragePort;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaProcessingWorkerTest {
    @Mock JpaAttachmentRepository attachments;
    @Mock JpaMessageRepository messages;
    @Mock JpaChatRepository chats;
    @Mock FfmpegMediaPort ffmpeg;
    @Mock FileStoragePort fileStorage;
    @Mock RabbitTemplate rabbitTemplate;

    MediaProcessingWorker worker;

    @BeforeEach
    void setUp() {
        worker = new MediaProcessingWorker(attachments, messages, chats, ffmpeg, fileStorage, rabbitTemplate, 0.7);
    }

    private AttachmentJpaEntity attachment(AttachmentKind kind, UUID messageId) {
        var a = new AttachmentJpaEntity();
        ReflectionTestUtils.setField(a, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(a, "kind", kind);
        ReflectionTestUtils.setField(a, "storageKey", "attachments/x.bin");
        ReflectionTestUtils.setField(a, "processingStatus", "QUEUED");
        ReflectionTestUtils.setField(a, "messageId", messageId);
        return a;
    }

    @Test
    void secretAttachmentIsSkipped() {
        UUID chatId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        var att = attachment(AttachmentKind.IMAGE, messageId);
        var msg = new MessageJpaEntity();
        ReflectionTestUtils.setField(msg, "id", messageId);
        ReflectionTestUtils.setField(msg, "chatId", chatId);
        var chat = new ChatJpaEntity();
        ReflectionTestUtils.setField(chat, "id", chatId);
        ReflectionTestUtils.setField(chat, "type", ChatType.SECRET);
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        when(messages.findById(messageId)).thenReturn(Optional.of(msg));
        when(chats.findById(chatId)).thenReturn(Optional.of(chat));

        worker.processAttachment(new MediaTaskEvent(att.getId(), "IMAGE", 0));
        assertEquals("SKIPPED", att.getProcessingStatus());
        verify(ffmpeg, never()).processImage(any());
    }

    private FfmpegMediaPort.Processed tempResult(byte[] data) throws Exception {
        Path dir = Files.createTempDirectory("media-test-");
        Path file = dir.resolve("out.jpg");
        Files.write(file, data);
        return new FfmpegMediaPort.Processed(file, data.length, "image/jpeg", "jpg");
    }

    @Test
    void imageIsProcessedToDone() throws Exception {
        var att = attachment(AttachmentKind.IMAGE, null);
        Path original = Path.of("/tmp/original.bin");
        var processed = tempResult(new byte[]{1, 2, 3});
        var thumb = tempResult(new byte[]{4, 5});
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        when(fileStorage.path("attachments/x.bin")).thenReturn(original);
        when(ffmpeg.processImage(original)).thenReturn(processed);
        when(ffmpeg.processImageThumb(original)).thenReturn(thumb);

        worker.processAttachment(new MediaTaskEvent(att.getId(), "IMAGE", 0));
        // временные файлы ffmpeg удалены, оригинал в память не читался
        assertFalse(Files.exists(processed.file()));
        assertFalse(Files.exists(thumb.file()));
        verify(fileStorage, never()).get(any());
        assertEquals("DONE", att.getProcessingStatus());
        assertEquals("image/jpeg", att.getProcessedContentType());
        assertEquals(3L, att.getProcessedSizeBytes());
        verify(fileStorage).put(startsWith("attachments/"), any(), eq(3L));
        assertEquals("image/jpeg", att.getThumbContentType());
        assertEquals(2L, att.getThumbSizeBytes());
        verify(fileStorage).put(startsWith("attachments/"), any(), eq(2L));
    }

    @Test
    void uploadFailureStillDeletesTempFile() throws Exception {
        var att = attachment(AttachmentKind.IMAGE, null);
        Path original = Path.of("/tmp/original.bin");
        var processed = tempResult(new byte[]{1, 2, 3});
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        when(fileStorage.path("attachments/x.bin")).thenReturn(original);
        when(ffmpeg.processImage(original)).thenReturn(processed);
        doThrow(new IllegalStateException("disk full")).when(fileStorage).put(any(), any(), anyLong());

        assertThrows(IllegalStateException.class,
                () -> worker.processAttachment(new MediaTaskEvent(att.getId(), "IMAGE", 0)));
        assertFalse(Files.exists(processed.file()));
    }

    @Test
    void documentIsSkipped() {
        var att = attachment(AttachmentKind.DOCUMENT, null);
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        worker.processAttachment(new MediaTaskEvent(att.getId(), "DOCUMENT", 0));
        assertEquals("SKIPPED", att.getProcessingStatus());
        verify(ffmpeg, never()).processImage(any());
    }
}
