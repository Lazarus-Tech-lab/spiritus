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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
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

        worker.processInTransaction(new MediaTaskEvent(att.getId(), "IMAGE", 0));
        assertEquals("SKIPPED", att.getProcessingStatus());
        verify(ffmpeg, never()).processImage(any());
    }

    @Test
    void imageIsProcessedToDone() {
        var att = attachment(AttachmentKind.IMAGE, null);
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        when(fileStorage.get("attachments/x.bin"))
                .thenReturn(new ByteArrayInputStream("pngbytes".getBytes(StandardCharsets.UTF_8)));
        when(ffmpeg.processImage(any())).thenReturn(new FfmpegMediaPort.Processed(new byte[]{1, 2, 3}, "image/jpeg", "jpg"));
        when(ffmpeg.processImageThumb(any())).thenReturn(new FfmpegMediaPort.Processed(new byte[]{4, 5}, "image/jpeg", "jpg"));

        worker.processInTransaction(new MediaTaskEvent(att.getId(), "IMAGE", 0));
        assertEquals("DONE", att.getProcessingStatus());
        assertEquals("image/jpeg", att.getProcessedContentType());
        assertEquals(3L, att.getProcessedSizeBytes());
        verify(fileStorage).put(startsWith("attachments/"), any(), eq(3L));
        assertEquals("image/jpeg", att.getThumbContentType());
        assertEquals(2L, att.getThumbSizeBytes());
        verify(fileStorage).put(startsWith("attachments/"), any(), eq(2L));
    }

    @Test
    void documentIsSkipped() {
        var att = attachment(AttachmentKind.DOCUMENT, null);
        when(attachments.findById(att.getId())).thenReturn(Optional.of(att));
        worker.processInTransaction(new MediaTaskEvent(att.getId(), "DOCUMENT", 0));
        assertEquals("SKIPPED", att.getProcessingStatus());
        verify(ffmpeg, never()).processImage(any());
    }
}
