package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.StickerPackService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.StickerWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** StickerPackController: стикерпаки (каталог/установка в профиль), PNG/WebP -> WebM при загрузке (#13). */
@RestController
@Tag(name = "StickerPacks")
@SecurityRequirement(name = "bearerAuth")
public class StickerPackController {
    private final StickerPackService stickerPackService;
    private final ApiMapper mapper;

    public StickerPackController(StickerPackService stickerPackService, ApiMapper mapper) {
        this.stickerPackService = stickerPackService;
        this.mapper = mapper;
    }

    @GetMapping("/api/sticker-packs")
    @Operation(summary = "Каталог публичных стикерпаков (?search= по названию)")
    public List<StickerWebDtos.StickerPackResponse> catalog(@AuthenticationPrincipal AuthenticatedUser principal,
                                                            @RequestParam(required = false) String search,
                                                            @RequestParam(required = false) String kind) {
        return stickerPackService.searchPacks(principal.userId(), search, kind).stream()
                .map(mapper::toStickerPackResponse).toList();
    }

    @PostMapping("/api/sticker-packs")
    @Operation(summary = "Создать стикерпак (сразу установлен себе)")
    public ResponseEntity<StickerWebDtos.StickerPackResponse> create(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                      @Valid @RequestBody StickerWebDtos.CreateStickerPackRequest request) {
        var view = stickerPackService.createPack(principal.userId(), request.title(), request.description(), request.isPublic(), request.kind());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toStickerPackResponse(view));
    }

    @GetMapping("/api/sticker-packs/{packId}")
    @Operation(summary = "Стикерпак со стикерами (публичный, свой или установленный)")
    public StickerWebDtos.StickerPackDetailResponse get(@AuthenticationPrincipal AuthenticatedUser principal,
                                                        @PathVariable UUID packId) {
        var detail = stickerPackService.getPack(principal.userId(), packId);
        return new StickerWebDtos.StickerPackDetailResponse(
                mapper.toStickerPackResponse(detail.view()),
                detail.stickers().stream().map(mapper::toStickerResponse).toList());
    }

    @PatchMapping("/api/sticker-packs/{packId}")
    @Operation(summary = "Изменить свой пак (title/description/previewStickerId/isPublic)")
    public StickerWebDtos.StickerPackResponse update(@AuthenticationPrincipal AuthenticatedUser principal,
                                                     @PathVariable UUID packId,
                                                     @RequestBody StickerWebDtos.UpdateStickerPackRequest request) {
        var view = stickerPackService.updatePack(principal.userId(), packId,
                request.title(), request.description(), request.previewStickerId(), request.isPublic());
        return mapper.toStickerPackResponse(view);
    }

    @DeleteMapping("/api/sticker-packs/{packId}")
    @Operation(summary = "Soft-delete своего пака (отправленные стикеры остаются)")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthenticatedUser principal,
                                       @PathVariable UUID packId) {
        stickerPackService.deletePack(principal.userId(), packId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(value = "/api/sticker-packs/{packId}/stickers", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Добавить стикер: PNG/WebP -> WebM 512x512 синхронно; до 120 стикеров в паке")
    public ResponseEntity<StickerWebDtos.StickerResponse> addSticker(@AuthenticationPrincipal AuthenticatedUser principal,
                                                                     @PathVariable UUID packId,
                                                                     @RequestParam("file") MultipartFile file,
                                                                     @RequestParam(required = false) String emoji,
                                                                     @RequestParam(required = false) Integer sortOrder,
                                                                     @RequestParam(required = false) String name,
                                                                     @RequestParam(required = false) List<String> emojis,
                                                                     @RequestParam(required = false) List<String> keywords) {
        try {
            var sticker = stickerPackService.addSticker(principal.userId(), packId,
                    file.getBytes(), file.getContentType(), emoji, sortOrder, name, emojis, keywords);
            return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toStickerResponse(sticker));
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
    }

    @PutMapping("/api/sticker-packs/{packId}/stickers/order")
    @Operation(summary = "Порядок стикеров своего пака (тело {stickerIds:[...]}), только владелец")
    public ResponseEntity<Void> reorderStickers(@AuthenticationPrincipal AuthenticatedUser principal,
                                                @PathVariable UUID packId,
                                                @Valid @RequestBody StickerWebDtos.StickerOrderRequest request) {
        stickerPackService.reorderStickers(principal.userId(), packId, request.stickerIds());
        return ResponseEntity.noContent().build();
    }

    @PutMapping(value = "/api/sticker-packs/{packId}/stickers/{stickerId}/content", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Заменить картинку стикера (rev+1), только владелец")
    public StickerWebDtos.StickerResponse replaceContent(@AuthenticationPrincipal AuthenticatedUser principal,
                                                         @PathVariable UUID packId,
                                                         @PathVariable UUID stickerId,
                                                         @RequestParam("file") MultipartFile file) {
        try {
            return mapper.toStickerResponse(stickerPackService.replaceStickerImage(principal.userId(), packId, stickerId,
                    file.getBytes(), file.getContentType()));
        } catch (IOException e) {
            throw ApiException.validation("failed to read uploaded file");
        }
    }

    @PatchMapping("/api/sticker-packs/{packId}/stickers/{stickerId}")
    @Operation(summary = "Изменить name/emojis/keywords стикера (null = не менять), только владелец")
    public StickerWebDtos.StickerResponse updateSticker(@AuthenticationPrincipal AuthenticatedUser principal,
                                                        @PathVariable UUID packId,
                                                        @PathVariable UUID stickerId,
                                                        @RequestBody StickerWebDtos.UpdateStickerRequest request) {
        return mapper.toStickerResponse(stickerPackService.updateSticker(principal.userId(), packId, stickerId,
                request.name(), request.emojis(), request.keywords()));
    }

    @DeleteMapping("/api/sticker-packs/{packId}/stickers/{stickerId}")
    @Operation(summary = "Убрать стикер из своего пака (отправленные снапшоты остаются)")
    public ResponseEntity<Void> removeSticker(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @PathVariable UUID packId,
                                              @PathVariable UUID stickerId) {
        stickerPackService.removeSticker(principal.userId(), packId, stickerId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/sticker-packs/{packId}/install")
    @Operation(summary = "Добавить стикерпак себе в профиль")
    public StickerWebDtos.StickerPackResponse install(@AuthenticationPrincipal AuthenticatedUser principal,
                                                      @PathVariable UUID packId) {
        return mapper.toStickerPackResponse(stickerPackService.installPack(principal.userId(), packId));
    }

    @GetMapping("/api/users/me/sticker-packs")
    @Operation(summary = "Сохранённые стикерпаки моего профиля")
    public List<StickerWebDtos.StickerPackResponse> mine(@AuthenticationPrincipal AuthenticatedUser principal,
                                                          @RequestParam(required = false) String kind) {
        return stickerPackService.listMine(principal.userId(), kind).stream()
                .map(mapper::toStickerPackResponse).toList();
    }

    @PutMapping("/api/sticker-packs/order")
    @Operation(summary = "Порядок установленных паков одного kind (?kind=STICKER|EMOJI, тело {packIds:[...]})")
    public ResponseEntity<Void> reorder(@AuthenticationPrincipal AuthenticatedUser principal,
                                        @RequestParam(required = false) String kind,
                                        @Valid @RequestBody StickerWebDtos.ReorderPacksRequest request) {
        stickerPackService.reorderPacks(principal.userId(), kind, request.packIds());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api/users/me/sticker-packs/{packId}")
    @Operation(summary = "Убрать стикерпак из профиля (сам пак не удаляется)")
    public ResponseEntity<Void> uninstall(@AuthenticationPrincipal AuthenticatedUser principal,
                                          @PathVariable UUID packId) {
        stickerPackService.uninstallPack(principal.userId(), packId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/sticker-packs/{packId}/stickers/{stickerId}/content")
    @Operation(summary = "Отдать WebM стикера (публичный пак или свой/установленный)")
    public ResponseEntity<InputStreamResource> content(@AuthenticationPrincipal AuthenticatedUser principal,
                                                       @PathVariable UUID packId,
                                                       @PathVariable UUID stickerId) {
        var content = stickerPackService.getStickerContent(principal.userId(), packId, stickerId);
        // #313 (P1 #12): файл стикера по id не меняется — клиент кэширует (private: ответ под авторизацией)
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.maxAge(java.time.Duration.ofDays(30)).cachePrivate())
                .contentType(MediaType.parseMediaType(content.contentType()))
                .contentLength(content.sizeBytes())
                .body(new InputStreamResource(content.input()));
    }
}
