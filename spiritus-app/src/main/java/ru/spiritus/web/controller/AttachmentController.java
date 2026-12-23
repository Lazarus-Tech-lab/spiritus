package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.domain.Attachment;
import ru.spiritus.domain.UploadSession;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.AttachmentWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@RequestMapping("/api/attachments")
@Tag(name = "Attachments")
@SecurityRequirement(name = "bearerAuth")
public class AttachmentController {
    private final AttachmentService attachmentService;
    private final ApiMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.VoiceListenService voiceListens;

    @org.springframework.beans.factory.annotation.Autowired
    private ru.spiritus.application.service.TranscriptionService transcriptions;

    /** #371: расшифровать голосовое или кружок (очередь; результат — в transcription вложения, событие message.updated). */
    @PostMapping("/{attachmentId}/transcription")
    @io.swagger.v3.oas.annotations.Operation(summary = "Расшифровать голосовое (сервер с TRANSCRIBE_API_URL)")
    public AttachmentWebDtos.TranscriptionResponse transcribe(@org.springframework.security.core.annotation.AuthenticationPrincipal
                                                              ru.spiritus.infrastructure.security.AuthenticatedUser principal,
                                                              @PathVariable UUID attachmentId) {
        var s = transcriptions.request(principal.userId(), attachmentId);
        return new AttachmentWebDtos.TranscriptionResponse(s.status(), s.text());
    }

    /** #351: отметить, что я прослушал голосовое или кружок (синхронно на всех устройствах; отправитель увидит). */
    @PostMapping("/{attachmentId}/listened")
    @io.swagger.v3.oas.annotations.Operation(summary = "Отметить прослушивание голосового или кружка")
    public org.springframework.http.ResponseEntity<Void> listened(@org.springframework.security.core.annotation.AuthenticationPrincipal
                                                                 ru.spiritus.infrastructure.security.AuthenticatedUser principal,
                                                                 @PathVariable UUID attachmentId) {
        voiceListens.mark(principal.userId(), attachmentId);
        return org.springframework.http.ResponseEntity.noContent().build();
    }

    public AttachmentController(AttachmentService attachmentService, ApiMapper mapper) {
        this.attachmentService = attachmentService;
        this.mapper = mapper;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Загрузить файл (multipart/form-data)")
    public ResponseEntity<AttachmentWebDtos.AttachmentResponse> upload(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                       @RequestParam("file") MultipartFile file,
                                                                       @RequestParam(value = "kind", required = false) String kind,
                                                                       @RequestParam(value = "durationSec", required = false) Integer durationSec,
                                                                       @RequestParam(value = "waveform", required = false) String waveform) {
        try {
            Attachment attachment = attachmentService.upload(
                    principal.userId(),
                    file.getOriginalFilename(),
                    file.getContentType(),
                    file.getSize(),
                    kind,
                    durationSec,
                    waveform,
                    file.getInputStream());
            return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toAttachmentResponse(attachment));
        } catch (java.io.IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
    }

    @GetMapping("/{attachmentId}/content")
    @Operation(summary = "Скачать файл (проверка прав на чат); variant=thumb|preview|original для изображений; "
            + "заголовок Range → 206 (пауза/дозагрузка на клиенте), неподдержанный → 200 с Accept-Ranges")
    public ResponseEntity<InputStreamResource> content(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID attachmentId,
                                                       @RequestParam(required = false) String variant,
                                                       @RequestHeader(value = HttpHeaders.RANGE, required = false) String range,
                                                       @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        var content = attachmentService.getContent(principal.userId(), attachmentId, variant);
        long total = content.sizeBytes();
        // #313 (P1 #12): кэш клиента. Явный вариант (thumb/preview/original) не меняется — 30 дней; без варианта ответ
        // может смениться (превью дозреет) — с проверкой по ETag. Права проверены выше, 304 отдаётся только своим.
        String etag = contentEtag(attachmentId, variant, total);
        org.springframework.http.CacheControl cache = variant != null && !variant.isBlank()
                ? org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePrivate()
                : org.springframework.http.CacheControl.noCache().cachePrivate();
        if (range == null && etagMatches(ifNoneMatch, etag)) {
            try { content.input().close(); } catch (java.io.IOException ignored) { }
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache).build();
        }
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(content.fileName(), StandardCharsets.UTF_8)
                .build();

        long[] bounds;
        try {
            bounds = parseRange(range, total);
        } catch (IllegalArgumentException unsatisfiable) {
            // Валидный Range вне файла: 416 + Content-Range: bytes */total (RFC 7233).
            try { content.input().close(); } catch (java.io.IOException ignored) { }
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + total)
                    .build();
        }
        if (bounds == null) {
            // Без Range (или заголовок не поддерживаем): полный ответ + Accept-Ranges.
            return ResponseEntity.ok()
                    .eTag(etag).cacheControl(cache)
                    .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                    .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                    .contentType(MediaType.parseMediaType(content.contentType()))
                    .contentLength(total)
                    .body(new InputStreamResource(content.input()));
        }
        long start = bounds[0];
        long end = bounds[1];
        long length = end - start + 1;
        return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                .eTag(etag).cacheControl(cache)
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + total)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(length)
                .body(new InputStreamResource(slice(content.input(), start, length)));
    }

    /**
     * Одиночный байтовый Range по RFC 7233: {@code bytes=start-end}, {@code bytes=start-},
     * {@code bytes=-suffix}. {@code null} — заголовок отсутствует/неподдерживаем (ответ 200);
     * {@link IllegalArgumentException} — файл не покрывает диапазон (416).
     */
    /** #313: ETag отданного файла — вложение, вариант и размер (превью и оригинал различаются размером). */
    static String contentEtag(UUID attachmentId, String variant, long size) {
        return "\"" + attachmentId + "-" + (variant == null || variant.isBlank() ? "auto" : variant) + "-" + size + "\"";
    }

    /** If-None-Match: список ETag через запятую, «*», слабые W/"…" сравниваются по значению. */
    static boolean etagMatches(String header, String etag) {
        if (header == null || header.isBlank()) return false;
        for (String part : header.split(",")) {
            String t = part.trim();
            if (t.equals("*")) return true;
            if (t.startsWith("W/")) t = t.substring(2);
            if (t.equals(etag)) return true;
        }
        return false;
    }

    static long[] parseRange(String header, long total) {
        if (header == null || !header.startsWith("bytes=")) return null;
        String spec = header.substring("bytes=".length()).trim();
        if (spec.isEmpty() || spec.contains(",")) return null; // мульти-Range не поддерживаем
        int dash = spec.indexOf('-');
        if (dash < 0) return null;
        String startPart = spec.substring(0, dash).trim();
        String endPart = spec.substring(dash + 1).trim();
        long start;
        long end;
        if (startPart.isEmpty()) {
            // Суффиксный Range: последние N байт (bytes=-N).
            long suffix;
            try {
                suffix = Long.parseLong(endPart);
            } catch (NumberFormatException e) {
                return null;
            }
            if (suffix <= 0 || total == 0) throw new IllegalArgumentException("unsatisfiable");
            start = Math.max(0, total - suffix);
            end = total - 1;
        } else {
            try {
                start = Long.parseLong(startPart);
                end = endPart.isEmpty() ? total - 1 : Long.parseLong(endPart);
            } catch (NumberFormatException e) {
                return null;
            }
            if (start < 0) return null;
            // невалидная пара (last < first) — заголовок игнорируем (200), это раньше 416
            if (!endPart.isEmpty() && end < start) return null;
            if (start >= total) throw new IllegalArgumentException("unsatisfiable");
            end = Math.min(end, total - 1);
        }
        return new long[]{start, end};
    }

    /** Пропускает первые {@code skip} байт потока и отдаёт срез длиной {@code length}. */
    private static java.io.InputStream slice(java.io.InputStream in, long skip, long length) {
        return new java.io.FilterInputStream(in) {
            private long toSkip = skip;
            private long left = length;

            private void doSkip() throws java.io.IOException {
                while (toSkip > 0) {
                    long skipped = in.skip(toSkip);
                    if (skipped <= 0) {
                        if (in.read() < 0) {
                            toSkip = 0;
                            break;
                        }
                        skipped = 1;
                    }
                    toSkip -= skipped;
                }
            }

            @Override
            public int read() throws java.io.IOException {
                doSkip();
                if (left <= 0) return -1;
                int b = super.read();
                if (b >= 0) left--;
                return b;
            }

            @Override
            public int read(byte[] b, int off, int len) throws java.io.IOException {
                doSkip();
                if (left <= 0) return -1;
                int n = super.read(b, off, (int) Math.min(len, left));
                if (n > 0) left -= n;
                return n;
            }
        };
    }

    @DeleteMapping("/{attachmentId}")
    @Operation(summary = "Удалить неподключённое вложение")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser principal,
                                       @PathVariable UUID attachmentId) {
        attachmentService.deleteUnattached(principal.userId(), attachmentId);
        return ResponseEntity.noContent().build();
    }

    // ---- #84 (этап 3): resumable-загрузка частями ----

    private AttachmentWebDtos.UploadStatusResponse status(UploadSession s) {
        return new AttachmentWebDtos.UploadStatusResponse(s.getId(), s.getReceivedSize(), s.getTotalSize(), s.getStatus());
    }

    @PostMapping("/uploads")
    @Operation(summary = "Старт дозагрузки файла (метаданные; дальше PUT чанков)")
    public ResponseEntity<AttachmentWebDtos.UploadStatusResponse> startUpload(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestBody AttachmentWebDtos.StartUploadRequest request) {
        UploadSession session = attachmentService.startUpload(principal.userId(), request.fileName(),
                request.contentType(), request.sizeBytes(), request.kind(), request.durationSec(), request.waveform());
        return ResponseEntity.status(HttpStatus.CREATED).body(status(session));
    }

    @GetMapping("/uploads/{uploadId}")
    @Operation(summary = "Состояние дозагрузки: с какого смещения продолжать")
    public AttachmentWebDtos.UploadStatusResponse uploadStatus(@AuthenticationPrincipal AuthenticatedUser principal,
                                                               @PathVariable UUID uploadId) {
        return status(attachmentService.getUpload(principal.userId(), uploadId));
    }

    @PutMapping(value = "/uploads/{uploadId}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @Operation(summary = "Отправить чанк с указанным смещением (offset = receivedSize)")
    public AttachmentWebDtos.UploadStatusResponse appendChunk(@AuthenticationPrincipal AuthenticatedUser principal,
                                                              @PathVariable UUID uploadId,
                                                              @RequestParam(defaultValue = "0") long offset,
                                                              @RequestBody byte[] chunk) {
        return status(attachmentService.appendChunk(principal.userId(), uploadId, offset, chunk));
    }

    @PostMapping("/uploads/{uploadId}/complete")
    @Operation(summary = "Завершить дозагрузку: собрать файл и создать вложение")
    public ResponseEntity<AttachmentWebDtos.AttachmentResponse> completeUpload(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable UUID uploadId) {
        Attachment attachment = attachmentService.completeUpload(principal.userId(), uploadId);
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toAttachmentResponse(attachment));
    }

    @DeleteMapping("/uploads/{uploadId}")
    @Operation(summary = "Отменить дозагрузку")
    public ResponseEntity<Void> cancelUpload(@AuthenticationPrincipal AuthenticatedUser principal,
                                             @PathVariable UUID uploadId) {
        attachmentService.cancelUpload(principal.userId(), uploadId);
        return ResponseEntity.noContent().build();
    }
}
