package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.AttachmentRepository;
import ru.spiritus.application.port.out.ChatRepository;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.MediaEventPublisher;
import ru.spiritus.application.port.out.MessageRepository;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.application.port.out.UploadSessionRepository;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.AttachmentKind;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.domain.UploadSession;

import java.io.InputStream;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** AttachmentService: загрузка контента по видам (kind/durationSec), лимит — текущий админ-лимит; claimForMessage; getContent. */
@Service
public class AttachmentService {
    public record AttachmentContent(InputStream input, String fileName, String contentType, long sizeBytes) {}

    private final AttachmentRepository attachmentRepository;
    private final FileStorage fileStorage;
    private final ChatRepository chatRepository;
    private final MessageRepository messageRepository;
    private final SystemSettingRepository settingsRepository;
    private final MediaEventPublisher mediaEventPublisher;
    private final UploadSessionRepository uploadSessionRepository;
    private final java.nio.file.Path uploadTmpDir;
    /** #405: картинка фона чата — доступ участникам; в unit-тестах может отсутствовать. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ru.spiritus.application.port.out.ChatWallpaperRepository wallpaperRepository;
    /** #313: очистка брошенных дозагрузок (RetentionJob); в unit-тестах может отсутствовать. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ru.spiritus.application.port.out.RetentionPort retentionPort;

    /** #735: загрузка файлов ботов по URL; в unit-тестах может отсутствовать. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ru.spiritus.application.port.out.LinkFetcher linkFetcher;

    public AttachmentService(AttachmentRepository attachmentRepository, FileStorage fileStorage,
                             ChatRepository chatRepository, MessageRepository messageRepository,
                             SystemSettingRepository settingsRepository, MediaEventPublisher mediaEventPublisher,
                             UploadSessionRepository uploadSessionRepository,
                             @org.springframework.beans.factory.annotation.Value("${spiritus.upload.tmp-dir:${java.io.tmpdir}/spiritus-uploads}") String uploadTmpDir) {
        this.attachmentRepository = attachmentRepository;
        this.fileStorage = fileStorage;
        this.chatRepository = chatRepository;
        this.messageRepository = messageRepository;
        this.settingsRepository = settingsRepository;
        this.mediaEventPublisher = mediaEventPublisher;
        this.uploadSessionRepository = uploadSessionRepository;
        this.uploadTmpDir = java.nio.file.Path.of(uploadTmpDir).toAbsolutePath().normalize();
    }

    private int maxUploadMb() {
        return settingsRepository.findByKey(SystemSetting.PLATFORM_KEY)
                .map(SystemSetting::getMaxUploadSizeMb)
                .orElse(SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB);
    }

    // ---- #84 (этап 3): resumable-загрузка частями; чанки копятся во временном файле ----

    /** Старт дозагрузки: метаданные проверяются сразу, файл собирается до [completeUpload]. */
    @Transactional
    public UploadSession startUpload(UUID uploaderId, String fileName, String contentType, long totalSize,
                                     String kindParam, Integer durationSec, String waveform) {
        if (totalSize <= 0) throw ApiException.validation("sizeBytes must be positive");
        int limitMb = maxUploadMb();
        if (totalSize > limitMb * 1024L * 1024L) {
            throw ApiException.payloadTooLarge("file exceeds max upload size of " + limitMb + "MB");
        }
        String normalizedType = contentType == null || contentType.isBlank()
                ? "application/octet-stream" : contentType.toLowerCase(Locale.ROOT);
        AttachmentKind kind = resolveKind(kindParam, normalizedType);
        if (kind == AttachmentKind.STICKER) {
            throw ApiException.validation("stickers are sent via sticker packs, not attachment upload");
        }
        Integer duration = null;
        if (kind == AttachmentKind.VOICE || kind == AttachmentKind.VIDEO_MESSAGE) {
            if (durationSec == null || durationSec < 1) {
                throw ApiException.validation("durationSec is required and must be >= 1 for VOICE/VIDEO_MESSAGE");
            }
            // Голосовое без лимита по времени; кружок ограничен 180 с.
            if (kind == AttachmentKind.VIDEO_MESSAGE && durationSec > 180) {
                throw ApiException.validation("durationSec must be <= 180 for VIDEO_MESSAGE");
            }
            duration = durationSec;
        }
        Attachment probe = Attachment.createUnattached(uploaderId, kind, "probe", normalizedType, 0, duration, "probe");
        try {
            probe.setWaveform(waveform);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        String tempFile = uploaderId + "-" + UUID.randomUUID() + ".part";
        try {
            java.nio.file.Files.createDirectories(uploadTmpDir);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("failed to prepare upload dir", e);
        }
        return uploadSessionRepository.save(UploadSession.create(
                uploaderId, sanitizeFileName(fileName), normalizedType,
                kindParam == null ? null : kindParam.trim(), duration, probe.getWaveform(), totalSize, tempFile));
    }

    /** Принять чанк по смещению receivedSize (клиент докачивает с этого места после обрыва). */
    @Transactional
    public UploadSession appendChunk(UUID uploaderId, UUID uploadId, long offset, byte[] chunk) {
        UploadSession session = requireUploadSession(uploaderId, uploadId);
        if (chunk == null || chunk.length == 0) throw ApiException.validation("chunk is empty");
        if (offset != session.getReceivedSize()) {
            throw ApiException.conflict("offset must be " + session.getReceivedSize());
        }
        // #421: размер — до записи (раньше доменная проверка срабатывала уже после того, как кусок попал в файл)
        if (chunk.length > session.getTotalSize() - offset) {
            throw ApiException.validation("chunk exceeds declared size");
        }
        try {
            java.nio.file.Files.createDirectories(uploadTmpDir);
            // #421: кусок пишется ровно по позиции offset, хвост за ней отрезается. Раньше — APPEND до сохранения
            // receivedSize в БД: если сохранение не прошло (рестарт, откат), повтор того же куска дописывался второй раз
            // и файл (кружок, видео) становился невоспроизводимым.
            try (var ch = java.nio.channels.FileChannel.open(uploadTmpDir.resolve(session.getTempFile()),
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)) {
                if (ch.size() < offset) {
                    throw ApiException.conflict("upload data is missing before offset " + offset + "; restart the upload");
                }
                ch.truncate(offset);
                ch.position(offset);
                var buf = java.nio.ByteBuffer.wrap(chunk);
                while (buf.hasRemaining()) ch.write(buf);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("failed to write chunk", e);
        }
        session.addChunk(offset, chunk.length);
        return uploadSessionRepository.save(session);
    }

    /** Завершить дозагрузку: временный файл уходит в FileStorage и становится обычным вложением. */
    @Transactional
    public Attachment completeUpload(UUID uploaderId, UUID uploadId) {
        UploadSession session = requireUploadSession(uploaderId, uploadId);
        if (!session.isComplete()) {
            throw ApiException.validation("upload is incomplete: " + session.getReceivedSize() + "/" + session.getTotalSize());
        }
        int limitMb = maxUploadMb();
        long size = session.getTotalSize();
        if (size > limitMb * 1024L * 1024L) {
            throw ApiException.payloadTooLarge("file exceeds max upload size of " + limitMb + "MB");
        }
        AttachmentKind kind = resolveKind(session.getKind(), session.getContentType());
        String storageKey = "attachments/" + UUID.randomUUID() + extensionOf(session.getFileName());
        java.nio.file.Path temp = uploadTmpDir.resolve(session.getTempFile());
        try (var in = java.nio.file.Files.newInputStream(temp)) {
            fileStorage.put(storageKey, in, size);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("failed to read upload temp file", e);
        }
        Attachment created = Attachment.createUnattached(
                uploaderId, kind, session.getFileName(), session.getContentType(), size,
                session.getDurationSec(), storageKey);
        created.setWaveform(session.getWaveform());
        Attachment saved = attachmentRepository.save(created);
        mediaEventPublisher.enqueueProcessing(saved);
        session.complete();
        uploadSessionRepository.save(session);
        try { java.nio.file.Files.deleteIfExists(temp); } catch (java.io.IOException ignored) {}
        return saved;
    }

    /**
     * #313: брошенные дозагрузки (не обновлялись с [before]) — строки и временные файлы, порцией до [limit].
     * Файл удаляется после удаления строки: при сбое остаётся «лишний» файл, а не строка без файла.
     */
    public int purgeStaleUploads(java.time.Instant before, int limit) {
        if (retentionPort == null) return 0;
        var stale = retentionPort.findStaleUploads(before, limit);
        if (stale.isEmpty()) return 0;
        retentionPort.deleteUploads(stale.stream().map(ru.spiritus.application.port.out.RetentionPort.StaleUpload::id).toList());
        for (var u : stale) {
            try { java.nio.file.Files.deleteIfExists(uploadTmpDir.resolve(u.tempFile())); } catch (java.io.IOException | RuntimeException ignored) {}
        }
        return stale.size();
    }

    /** Отменить дозагрузку и убрать временный файл. */
    @Transactional
    public void cancelUpload(UUID uploaderId, UUID uploadId) {
        UploadSession session = requireUploadSession(uploaderId, uploadId);
        uploadSessionRepository.delete(session);
        try { java.nio.file.Files.deleteIfExists(uploadTmpDir.resolve(session.getTempFile())); } catch (java.io.IOException ignored) {}
    }

    @Transactional(readOnly = true)
    public UploadSession getUpload(UUID uploaderId, UUID uploadId) {
        return requireUploadSession(uploaderId, uploadId);
    }

    private UploadSession requireUploadSession(UUID uploaderId, UUID uploadId) {
        UploadSession session = uploadSessionRepository.findById(uploadId)
                .orElseThrow(() -> ApiException.notFound("upload"));
        if (!session.getUserId().equals(uploaderId)) {
            throw ApiException.forbidden("upload belongs to another user");
        }
        return session;
    }

    /**
     * kind определяется по content-type (IMAGE/AUDIO/VIDEO/DOCUMENT) или заявленному kind для VOICE/VIDEO_MESSAGE.
     * Для голосовых/видеосообщений durationSec обязателен и не более 180 с (400). Размер — по админ-лимиту (413).
     * waveform — только для VOICE: base64 от ≤100 байт громкости (400 при нарушении).
     */
    @Transactional
    public Attachment upload(UUID uploaderId, String fileName, String contentType, long sizeBytes,
                             String kindParam, Integer durationSec, String waveform, InputStream input) {
        int limitMb = settingsRepository.findByKey(SystemSetting.PLATFORM_KEY)
                .map(SystemSetting::getMaxUploadSizeMb)
                .orElse(SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB);
        if (sizeBytes > limitMb * 1024L * 1024L) {
            throw ApiException.payloadTooLarge("file exceeds max upload size of " + limitMb + "MB");
        }
        String normalizedType = contentType == null || contentType.isBlank()
                ? "application/octet-stream" : contentType.toLowerCase(Locale.ROOT);
        AttachmentKind kind = resolveKind(kindParam, normalizedType);
        if (kind == AttachmentKind.STICKER) {
            throw ApiException.validation("stickers are sent via sticker packs, not attachment upload");
        }
        Integer duration = null;
        if (kind == AttachmentKind.VOICE || kind == AttachmentKind.VIDEO_MESSAGE) {
            if (durationSec == null || durationSec < 1) {
                throw ApiException.validation("durationSec is required and must be >= 1 for VOICE/VIDEO_MESSAGE");
            }
            // Голосовое без лимита по времени; кружок ограничен 180 с.
            if (kind == AttachmentKind.VIDEO_MESSAGE && durationSec > 180) {
                throw ApiException.validation("durationSec must be <= 180 for VIDEO_MESSAGE");
            }
            duration = durationSec;
        }
        // Проверяем волну до записи файла, чтобы не оставлять мусор в хранилище.
        Attachment probe = Attachment.createUnattached(uploaderId, kind, "probe", normalizedType, 0, duration, "probe");
        try {
            probe.setWaveform(waveform);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        String safeName = sanitizeFileName(fileName);
        String storageKey = "attachments/" + UUID.randomUUID() + extensionOf(safeName);
        fileStorage.put(storageKey, input, sizeBytes);
        try {
            Attachment created = Attachment.createUnattached(
                    uploaderId, kind, safeName, normalizedType, sizeBytes, duration, storageKey);
            created.setWaveform(probe.getWaveform());
            Attachment saved = attachmentRepository.save(created);
            mediaEventPublisher.enqueueProcessing(saved);
            return saved;
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
    }

    /** Привязка вложений к сообщению: принадлежат отправителю и ещё не присоединены. */
    @Transactional
    public void claimForMessage(UUID senderId, UUID messageId, Collection<UUID> attachmentIds) {
        if (attachmentIds == null || attachmentIds.isEmpty()) return;
        // #313: сообщение и чат — один раз, а не на каждое вложение. Секретные шифрованные файлы медиа-воркер пропускает.
        boolean secret = messageRepository.findById(messageId)
                .flatMap(m -> chatRepository.findChatById(m.getChatId()))
                .map(c -> c.isSecret()).orElse(false);
        for (UUID attachmentId : attachmentIds) {
            if (attachmentId == null) continue;
            Attachment attachment = attachmentRepository.findById(attachmentId)
                    .orElseThrow(() -> ApiException.notFound("attachment"));
            if (!attachment.getUploaderId().equals(senderId)) {
                throw ApiException.forbidden("attachment belongs to another user");
            }
            if (attachment.isAttached()) {
                throw ApiException.validation("attachment is already attached to a message");
            }
            attachment.attachTo(messageId);
            if (secret) attachment.setProcessingStatus(Attachment.STATUS_SKIPPED);
            attachmentRepository.save(attachment);
        }
    }

    @Transactional(readOnly = true)
    public AttachmentContent getContent(UUID currentUserId, UUID attachmentId) {
        return getContent(currentUserId, attachmentId, null);
    }

    /**
     * #84: variant = thumb | preview | original (null — preview, если готов, иначе оригинал).
     * thumb при отсутствии отдаёт preview/оригинал, чтобы старые вложения не ломались.
     */
    public AttachmentContent getContent(UUID currentUserId, UUID attachmentId, String variant) {
        Attachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("attachment"));
        if (attachment.getMessageId() != null) {
            var message = messageRepository.findById(attachment.getMessageId())
                    .orElseThrow(() -> ApiException.notFound("message"));
            if (message.isDeleted()) {
                // Файл удалённого сообщения больше не отдаём (раньше скрывался только текст).
                throw ApiException.notFound("attachment");
            }
            chatRepository.findParticipant(message.getChatId(), currentUserId)
                    .orElseThrow(() -> ApiException.forbidden("not a chat participant"));
        } else if (!attachment.getUploaderId().equals(currentUserId)
                && (wallpaperRepository == null || !wallpaperRepository.isWallpaperOfChatWith(attachmentId, currentUserId))) {
            // #405: картинку фона чата от администратора видят участники этого чата
            throw ApiException.forbidden("attachment is not attached to any message");
        }
        if ("thumb".equals(variant) && attachment.hasThumb()) {
            return new AttachmentContent(fileStorage.get(attachment.getThumbStorageKey()),
                    attachment.getFileName(), attachment.getThumbContentType(), attachment.getThumbSizeBytes());
        }
        if (!"original".equals(variant) && attachment.hasProcessedVariant()) {
            // После DONE медиа-воркера отдаётся оптимизированный вариант (preview), оригинал — fallback.
            return new AttachmentContent(fileStorage.get(attachment.getProcessedStorageKey()),
                    attachment.getFileName(), attachment.getProcessedContentType(), attachment.getProcessedSizeBytes());
        }
        return new AttachmentContent(fileStorage.get(attachment.getStorageKey()),
                attachment.getFileName(), attachment.getContentType(), attachment.getSizeBytes());
    }

    @Transactional
    public void deleteUnattached(UUID currentUserId, UUID attachmentId) {
        Attachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("attachment"));
        if (!attachment.getUploaderId().equals(currentUserId)) {
            throw ApiException.forbidden("attachment belongs to another user");
        }
        if (attachment.isAttached()) {
            throw ApiException.validation("attached files cannot be deleted here");
        }
        fileStorage.delete(attachment.getStorageKey());
        attachmentRepository.delete(attachment);
    }

    @Transactional(readOnly = true)
    public List<Attachment> forMessage(UUID messageId) {
        return attachmentRepository.findByMessageId(messageId);
    }

    @Transactional(readOnly = true)
    public List<Attachment> forMessages(java.util.Collection<UUID> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        return attachmentRepository.findByMessageIds(messageIds);
    }

    @Transactional(readOnly = true)
    public Attachment getById(UUID attachmentId) {
        return attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> ApiException.notFound("attachment"));
    }

    // ---- #735: файлы ботов (Bot API: file_id = id вложения) ----

    public static final long BOT_URL_PHOTO_MAX_BYTES = 5L * 1024 * 1024;
    public static final long BOT_URL_FILE_MAX_BYTES = 20L * 1024 * 1024;
    public static final long BOT_URL_TOTAL_TIMEOUT_MS = 30_000;
    public static final int BOT_URL_MAX_REDIRECTS = 3;
    private static final java.util.Set<String> URL_REJECTED = java.util.Set.of("address not allowed", "scheme not allowed",
            "no host", "userinfo not allowed", "cannot resolve host");

    /**
     * Загрузка файла по http(s)-ссылке от имени бота. Адрес каждого хопа проверяет {@code LinkFetcher} (SSRF),
     * редиректов — не больше {@link #BOT_URL_MAX_REDIRECTS}, фото до 5 МБ, остальное до 20 МБ, 30 с на весь запрос.
     */
    public Attachment uploadFromUrlForBot(UUID botId, String url, String kindParam, Integer durationSec) {
        if (linkFetcher == null) throw ApiException.validation("wrong HTTP URL");
        AttachmentKind kind = resolveKind(kindParam, "application/octet-stream");
        long max = kind == AttachmentKind.IMAGE ? BOT_URL_PHOTO_MAX_BYTES : BOT_URL_FILE_MAX_BYTES;
        java.net.URI uri;
        try {
            uri = new java.net.URI(url == null ? "" : url.trim());
        } catch (java.net.URISyntaxException e) {
            throw ApiException.validation("wrong HTTP URL");
        }
        long deadline = System.currentTimeMillis() + BOT_URL_TOTAL_TIMEOUT_MS;
        ru.spiritus.application.port.out.LinkFetcher.Response response;
        int redirects = 0;
        while (true) {
            long left = deadline - System.currentTimeMillis();
            if (left <= 0) throw ApiException.validation("failed to get HTTP URL content");
            try {
                response = linkFetcher.fetch(uri, max, left);
            } catch (java.io.IOException e) {
                throw ApiException.validation(URL_REJECTED.contains(String.valueOf(e.getMessage()))
                        ? "wrong HTTP URL" : "failed to get HTTP URL content");
            }
            int st = response.status();
            if ((st == 301 || st == 302 || st == 303 || st == 307 || st == 308) && response.location() != null) {
                if (++redirects > BOT_URL_MAX_REDIRECTS) throw ApiException.validation("wrong HTTP URL");
                try {
                    uri = uri.resolve(response.location().trim());
                } catch (IllegalArgumentException e) {
                    throw ApiException.validation("wrong HTTP URL");
                }
                continue;
            }
            break;
        }
        if (response.status() != 200 || response.body() == null || response.body().length == 0) {
            throw ApiException.validation("failed to get HTTP URL content");
        }
        if (response.truncated()) throw ApiException.validation("file is too big");
        String type = response.contentType() == null ? "application/octet-stream"
                : response.contentType().split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (type.isEmpty()) type = "application/octet-stream";
        if (kind == AttachmentKind.IMAGE && !type.startsWith("image/")) {
            throw ApiException.validation("wrong type of the web page content");
        }
        String path = uri.getPath() == null ? "" : uri.getPath();
        String name = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        byte[] body = response.body();
        return upload(botId, name, type, body.length, kindParam, durationSec, null, new java.io.ByteArrayInputStream(body));
    }

    /** Вложение, к которому у бота есть доступ: он загрузчик либо участник живого не-SECRET чата сообщения. Иначе 400. */
    @Transactional(readOnly = true)
    public Attachment requireBotAccess(UUID botId, UUID attachmentId) {
        Attachment a = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> ApiException.validation("wrong file_id"));
        if (a.getUploaderId().equals(botId)) return a;
        if (a.getMessageId() == null) throw ApiException.validation("wrong file_id");
        var message = messageRepository.findById(a.getMessageId()).orElse(null);
        if (message == null || message.isDeleted()) throw ApiException.validation("wrong file_id");
        boolean secret = chatRepository.findChatById(message.getChatId()).map(c -> c.isSecret()).orElse(true);
        if (secret || chatRepository.findParticipant(message.getChatId(), botId).isEmpty()) {
            throw ApiException.validation("wrong file_id");
        }
        return a;
    }

    /** Содержимое оригинала файла для бота (getFile / GET /file/bot..). */
    @Transactional(readOnly = true)
    public AttachmentContent botContent(UUID botId, UUID attachmentId) {
        Attachment a = requireBotAccess(botId, attachmentId);
        return new AttachmentContent(fileStorage.get(a.getStorageKey()), a.getFileName(), a.getContentType(), a.getSizeBytes());
    }

    /**
     * file_id из запроса отправки -> id вложений, которые можно привязать к сообщению бота: свежезагруженный файл
     * берётся как есть, остальные (уже отправленные, из входящих) клонируются — как при пересылке.
     */
    @Transactional
    public List<UUID> resolveForBotSend(UUID botId, Collection<UUID> fileIds) {
        List<UUID> out = new java.util.ArrayList<>();
        if (fileIds == null) return out;
        // #750: порядок вложений = сортировка по createdAt; ставим всем (и новым, и копиям) монотонные метки по порядку запроса
        java.time.Instant base = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        int i = 0;
        for (UUID id : fileIds) {
            if (id == null) continue;
            Attachment a = requireBotAccess(botId, id);
            if (!(!a.isAttached() && a.getUploaderId().equals(botId))) {
                a = a.copyFor(botId, null);
            }
            a.restamp(base.plus(i++, java.time.temporal.ChronoUnit.MICROS));
            out.add(attachmentRepository.save(a).getId());
        }
        return out;
    }

    static AttachmentKind resolveKind(String kindParam, String normalizedContentType) {
        if (kindParam != null && !kindParam.isBlank()) {
            try {
                return AttachmentKind.valueOf(kindParam.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.validation("unsupported attachment kind: " + kindParam);
            }
        }
        if (normalizedContentType.startsWith("image/")) return AttachmentKind.IMAGE;
        if (normalizedContentType.startsWith("audio/")) return AttachmentKind.AUDIO;
        if (normalizedContentType.startsWith("video/")) return AttachmentKind.VIDEO;
        return AttachmentKind.DOCUMENT;
    }

    static String sanitizeFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) return "file";
        String name = fileName.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.isBlank() || name.equals(".") || name.equals("..")) return "file";
        return name.length() > 255 ? name.substring(name.length() - 255) : name;
    }

    static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        String ext = fileName.substring(dot + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return ext.isEmpty() ? "" : "." + ext;
    }
}
