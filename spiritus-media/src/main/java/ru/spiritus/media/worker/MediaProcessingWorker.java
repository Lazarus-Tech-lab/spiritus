package ru.spiritus.media.worker;

import com.rabbitmq.client.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import ru.spiritus.media.domain.AttachmentKind;
import ru.spiritus.media.domain.ChatType;
import ru.spiritus.media.messaging.MediaTaskEvent;
import ru.spiritus.media.messaging.RabbitConfig;
import ru.spiritus.media.persistence.JpaAttachmentRepository;
import ru.spiritus.media.persistence.JpaChatRepository;
import ru.spiritus.media.persistence.JpaMessageRepository;
import ru.spiritus.media.persistence.entity.AttachmentJpaEntity;
import ru.spiritus.media.port.out.FfmpegMediaPort;
import ru.spiritus.media.port.out.FileStoragePort;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * MediaProcessingWorker (опциональный): IMAGE сразу, AUDIO при CPU ниже порога, VIDEO — после delay-очереди и на низкой нагрузке.
 * Конкурентность 1 (конфиг контенера), ретраи x3 -> DLQ. Секретные файлы и стикеры пропускает (SKIPPED).
 */
@Component
@ConditionalOnProperty(name = "spiritus.media-worker.enabled", havingValue = "true")
public class MediaProcessingWorker {
    private static final Logger log = LoggerFactory.getLogger(MediaProcessingWorker.class);
    static final String STATUS_PROCESSING = "PROCESSING";
    static final String STATUS_DONE = "DONE";
    static final String STATUS_FAILED = "FAILED";
    static final String STATUS_SKIPPED = "SKIPPED";
    static final int MAX_ATTEMPTS = 3;

    private final JpaAttachmentRepository attachments;
    private final JpaMessageRepository messages;
    private final JpaChatRepository chats;
    private final FfmpegMediaPort ffmpeg;
    private final FileStoragePort fileStorage;
    private final RabbitTemplate rabbitTemplate;
    private final double maxLoadRatio;

    public MediaProcessingWorker(JpaAttachmentRepository attachments, JpaMessageRepository messages,
                                 JpaChatRepository chats, FfmpegMediaPort ffmpeg, FileStoragePort fileStorage,
                                 RabbitTemplate rabbitTemplate,
                                 @Value("${spiritus.media-worker.max-load-ratio:0.7}") double maxLoadRatio) {
        this.attachments = attachments;
        this.messages = messages;
        this.chats = chats;
        this.ffmpeg = ffmpeg;
        this.fileStorage = fileStorage;
        this.rabbitTemplate = rabbitTemplate;
        this.maxLoadRatio = maxLoadRatio;
    }

    @RabbitListener(queues = RabbitConfig.MEDIA_QUEUE)
    public void onMessage(MediaTaskEvent event, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        AttachmentsWork work = null;
        try {
            work = process(event);
            channel.basicAck(deliveryTag, false);
        } catch (RuntimeException e) {
            log.error("media processing failed for attachment {} (attempt {}): {}",
                    event == null ? null : event.attachmentId(), event == null ? -1 : event.attempt(), e.getMessage(), e);
            handleFailure(event, channel, deliveryTag);
        }
    }

    private AttachmentsWork process(MediaTaskEvent event) {
        if (event == null || event.attachmentId() == null) {
            return null;
        }
        return processAttachment(event);
    }

    /**
     * #313: намеренно БЕЗ общей транзакции — соединение пула БД не держится на время ожидания нагрузки и ffmpeg.
     * БД трогаем короткими вызовами репозитория: чтение метаданных, отметка PROCESSING, финальный save.
     * Оригинал ffmpeg читает прямо из хранилища (по пути), результат — файл на диске, в хранилище уходит потоком.
     */
    public AttachmentsWork processAttachment(MediaTaskEvent event) {
        AttachmentJpaEntity attachment = attachments.findById(event.attachmentId()).orElse(null);
        if (attachment == null) {
            log.warn("media task for missing attachment {}", event.attachmentId());
            return null;
        }
        if (STATUS_DONE.equals(attachment.getProcessingStatus()) || STATUS_SKIPPED.equals(attachment.getProcessingStatus())) {
            return null;
        }
        AttachmentKind kind = attachment.getKind();
        if (kind != AttachmentKind.IMAGE && kind != AttachmentKind.AUDIO && kind != AttachmentKind.VIDEO) {
            mark(attachment, STATUS_SKIPPED);
            return null;
        }
        if (isSecretAttachment(attachment)) {
            mark(attachment, STATUS_SKIPPED);
            return null;
        }
        if (kind != AttachmentKind.IMAGE) {
            waitForLowLoad(kind);
        }
        mark(attachment, STATUS_PROCESSING);
        Path original = fileStorage.path(attachment.getStorageKey());
        String processedKey;
        long processedSize;
        try (FfmpegMediaPort.Processed processed = switch (kind) {
            case IMAGE -> ffmpeg.processImage(original);
            case AUDIO -> ffmpeg.processAudio(original);
            case VIDEO -> ffmpeg.processVideo(original);
            default -> throw new IllegalStateException("unsupported kind " + kind);
        }) {
            processedKey = "attachments/" + UUID.randomUUID() + "-processed." + processed.extension();
            store(processedKey, processed);
            processedSize = processed.sizeBytes();
            attachment.setProcessedStorageKey(processedKey);
            attachment.setProcessedContentType(processed.contentType());
            attachment.setProcessedSizeBytes(processedSize);
        }
        if (kind == AttachmentKind.IMAGE) {
            // #84: отдельная миниатюра для превью в ленте; сбой миниатюры не валит весь медиа-таск.
            try (FfmpegMediaPort.Processed thumb = ffmpeg.processImageThumb(original)) {
                String thumbKey = "attachments/" + UUID.randomUUID() + "-thumb." + thumb.extension();
                store(thumbKey, thumb);
                attachment.setThumbStorageKey(thumbKey);
                attachment.setThumbContentType(thumb.contentType());
                attachment.setThumbSizeBytes(thumb.sizeBytes());
            } catch (RuntimeException e) {
                log.warn("thumb generation failed for attachment {}: {}", attachment.getId(), e.getMessage());
            }
        }
        attachment.setProcessingStatus(STATUS_DONE);
        attachments.save(attachment);
        log.info("media processed attachment {} kind={} {} -> {} ({} bytes)",
                attachment.getId(), kind, attachment.getStorageKey(), processedKey, processedSize);
        return new AttachmentsWork();
    }

    /** Потоковая выгрузка результата ffmpeg в хранилище (без чтения файла в память). */
    private void store(String key, FfmpegMediaPort.Processed processed) {
        try (var in = Files.newInputStream(processed.file())) {
            fileStorage.put(key, in, processed.sizeBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to upload processed file", e);
        }
    }

    private record AttachmentsWork() {}

    private boolean isSecretAttachment(AttachmentJpaEntity attachment) {
        if (attachment.getMessageId() == null) return false;
        return messages.findById(attachment.getMessageId())
                .flatMap(m -> chats.findById(m.getChatId()))
                .map(c -> c.getType() == ChatType.SECRET)
                .orElse(false);
    }

    private void mark(AttachmentJpaEntity attachment, String status) {
        attachment.setProcessingStatus(status);
        attachments.save(attachment);
    }

    private void handleFailure(MediaTaskEvent event, Channel channel, long deliveryTag) throws IOException {
        if (event != null && event.attempt() + 1 < MAX_ATTEMPTS) {
            publishRetry(event.nextAttempt());
            channel.basicAck(deliveryTag, false);
        } else {
            channel.basicNack(deliveryTag, false, false);
        }
    }

    private void publishRetry(MediaTaskEvent retry) {
        String routingKey;
        int priority;
        AttachmentKind kind;
        try {
            kind = AttachmentKind.valueOf(retry.kind());
        } catch (RuntimeException e) {
            kind = AttachmentKind.DOCUMENT;
        }
        if (kind == AttachmentKind.IMAGE) {
            routingKey = "media.image";
            priority = 9;
        } else if (kind == AttachmentKind.VIDEO) {
            routingKey = "media.delayed";
            priority = 1;
        } else {
            routingKey = "media.audio";
            priority = 5;
        }
        MessagePostProcessor priorityPostProcessor = message -> {
            message.getMessageProperties().setPriority(priority);
            return message;
        };
        rabbitTemplate.convertAndSend(RabbitConfig.MEDIA_EXCHANGE, routingKey, retry, priorityPostProcessor);
    }

    /** AUDIO/VIDEO только при нагрузке ниже порога: сон и перепроверка (IMAGE — сразу, без проверки). */
    void waitForLowLoad(AttachmentKind kind) {
        int waits = 0;
        while (normalizedLoad() >= maxLoadRatio && waits < 40) {
            log.info("media: CPU load high ({}) before {} task, waiting...", String.format("%.2f", normalizedLoad()), kind);
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            waits++;
        }
        if (waits >= 40) {
            log.warn("media: load still high after waiting, processing {} anyway", kind);
        }
    }

    double normalizedLoad() {
        var os = ManagementFactory.getPlatformMXBean(com.sun.management.OperatingSystemMXBean.class);
        double load = os.getSystemLoadAverage();
        int processors = Math.max(1, Runtime.getRuntime().availableProcessors());
        if (load < 0) return 0.0;
        return load / processors;
    }
}
