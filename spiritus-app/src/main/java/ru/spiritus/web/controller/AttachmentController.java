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
    @Operation(summary = "Скачать файл (проверка прав на чат); variant=thumb|preview|original для изображений")
    public ResponseEntity<InputStreamResource> content(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID attachmentId,
                                                       @RequestParam(required = false) String variant) {
        var content = attachmentService.getContent(principal.userId(), attachmentId, variant);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(content.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.sizeBytes())
                .body(new InputStreamResource(content.input()));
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
