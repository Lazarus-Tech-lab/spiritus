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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.AttachmentService;
import ru.spiritus.domain.Attachment;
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
}
