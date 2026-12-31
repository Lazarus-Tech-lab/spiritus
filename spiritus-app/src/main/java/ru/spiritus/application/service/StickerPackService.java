package ru.spiritus.application.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.port.out.FfmpegPort;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.StickerPackRepository;
import ru.spiritus.application.port.out.SystemSettingRepository;
import ru.spiritus.domain.Sticker;
import ru.spiritus.domain.StickerPack;
import ru.spiritus.domain.SystemSetting;
import ru.spiritus.domain.UserStickerPack;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** StickerPackService: паки, синхронная конвертация PNG/WebP/GIF -> WebP (анимация GIF сохраняется), установка в профиль, снапшоты для отправки. */
@Service
public class StickerPackService {
    public record PackView(StickerPack pack, long stickerCount, boolean installedByMe) {}
    public record PackDetail(PackView view, List<Sticker> stickers) {}
    public record StickerSnapshot(UUID stickerId, UUID packId, String storageKey, String contentType, long sizeBytes) {}
    public record StickerContent(InputStream input, String contentType, long sizeBytes) {}

    static final int MAX_STICKERS_PER_PACK = 120;
    /** Потолок одного стикера: MIN(лимит платформы, 10 МБ) — стикер не бывает большим. */
    static final long MAX_STICKER_BYTES = 10L * 1024 * 1024;
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] RIFF = {'R', 'I', 'F', 'F'};
    private static final byte[] WEBP = {'W', 'E', 'B', 'P'}; // в RIFF-контейнере смещение 8
    private static final byte[] WEBM_SIGNATURE = {0x1A, 0x45, (byte) 0xDF, (byte) 0xA3};
    private static final byte[] GIF_SIGNATURE = {'G', 'I', 'F'}; // GIF87a / GIF89a

    private final StickerPackRepository repository;
    private final FfmpegPort ffmpeg;
    private final FileStorage fileStorage;
    private final SystemSettingRepository settingsRepository;

    public StickerPackService(StickerPackRepository repository, FfmpegPort ffmpeg, FileStorage fileStorage,
                              SystemSettingRepository settingsRepository) {
        this.repository = repository;
        this.ffmpeg = ffmpeg;
        this.fileStorage = fileStorage;
        this.settingsRepository = settingsRepository;
    }

    @Transactional
    public PackView createPack(UUID ownerId, String title, String description, Boolean isPublic) {
        return createPack(ownerId, title, description, isPublic, StickerPack.STICKER);
    }

    /** #319: kind — STICKER (по умолчанию) или EMOJI (свои смайлики). */
    @Transactional
    public PackView createPack(UUID ownerId, String title, String description, Boolean isPublic, String kind) {
        if (kind != null && !StickerPack.STICKER.equals(kind) && !StickerPack.EMOJI.equals(kind)) {
            throw ApiException.validation("kind must be STICKER or EMOJI");
        }
        StickerPack pack;
        try {
            pack = StickerPack.create(ownerId, title, description, isPublic == null || isPublic).withKind(kind);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        pack = repository.savePack(pack);
        repository.saveUserPack(UserStickerPack.create(ownerId, pack.getId(), nextInstallSortOrder(ownerId)));
        return toView(pack, ownerId);
    }

    @Transactional
    public PackView updatePack(UUID currentUserId, UUID packId, String title, String description,
                               UUID previewStickerId, Boolean isPublic) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        if (previewStickerId != null) {
            Sticker preview = repository.findStickerById(previewStickerId)
                    .orElseThrow(() -> ApiException.notFound("sticker"));
            if (!preview.getPackId().equals(packId)) {
                throw ApiException.validation("preview sticker must belong to this pack");
            }
        }
        try {
            pack.update(title, description, previewStickerId, isPublic);
        } catch (IllegalArgumentException e) {
            throw ApiException.validation(e.getMessage());
        }
        return toView(repository.savePack(pack), currentUserId);
    }

    /** Soft-delete: пак пропадает из каталога и установленных библиотек, отправленные снапшоты не трогаем. */
    @Transactional
    public void deletePack(UUID currentUserId, UUID packId) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        pack.softDelete(Instant.now());
        repository.savePack(pack);
    }

    /** PNG/WebP/GIF -> WebP 512x512 с альфой синхронно (GIF — анимированный WebP); до 120 стикеров в паке; первый стикер становится превью. */
    @Transactional
    public Sticker addSticker(UUID currentUserId, UUID packId, byte[] imageData, String declaredContentType,
                              String emoji, Integer sortOrder) {
        return addSticker(currentUserId, packId, imageData, declaredContentType, emoji, sortOrder, null, null, null);
    }

    /** #457: name/emojis/keywords. Без emojis старый emoji становится emojis=[emoji]; для EMOJI-пака name и emojis обязательны (400), размер 160x160 (#481). */
    @Transactional
    public Sticker addSticker(UUID currentUserId, UUID packId, byte[] imageData, String declaredContentType,
                              String emoji, Integer sortOrder, String name, List<String> emojis, List<String> keywords) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        boolean emojiPack = StickerPack.EMOJI.equals(pack.getKind());
        List<String> emojiList = emojis != null && !emojis.isEmpty() ? emojis
                : (emoji != null && !emoji.isBlank() ? List.of(emoji) : List.of());
        emojiList = validateEmojis(emojiList, emojiPack);
        List<String> kw = validateKeywords(keywords);
        List<Sticker> existing = repository.findStickersByPackId(packId);
        String finalName = name == null || name.isBlank() ? null : name.trim();
        if (finalName != null) {
            validateName(finalName);
            ensureNameUnique(existing, finalName, null);
        } else if (emojiPack) {
            throw ApiException.validation("name is required for emoji");
        }
        if (!emojiList.isEmpty()) emoji = emojiList.get(0);
        if (emoji != null && emoji.length() > 32) {
            throw ApiException.validation("emoji must be at most 32 characters");
        }
        long count = repository.countStickersByPackId(packId);
        if (count >= MAX_STICKERS_PER_PACK) {
            throw ApiException.validation("sticker pack is limited to 120 stickers");
        }
        int size = emojiPack ? EMOJI_SIZE : STICKER_SIZE;
        FfmpegPort.Converted converted = convertImage(imageData, declaredContentType, size);
        // Расширение по фактическому типу: стикер — картинка (WebP, у GIF входа тоже WebP),
        // а не видео (#13, фикс прозрачности).
        String storageKey = "stickers/" + UUID.randomUUID() + ".webp";
        fileStorage.put(storageKey, new java.io.ByteArrayInputStream(converted.data()), converted.data().length);
        Sticker sticker = repository.saveSticker(Sticker.create(
                packId, storageKey, converted.contentType(), converted.data().length,
                size, size, emoji, sortOrder == null ? nextStickerSortOrder(existing) : sortOrder));
        sticker.updateMeta(finalName, emojiList, kw);
        sticker = repository.saveSticker(sticker);
        if (pack.getPreviewStickerId() == null) {
            pack.setPreviewStickerId(sticker.getId());
            repository.savePack(pack);
        }
        return sticker;
    }

    /** #603: max+1 среди неудалённых (раньше count — после удалений давал дубли и «прыжки»). */
    private static int nextStickerSortOrder(List<Sticker> existing) {
        return existing.stream().mapToInt(x -> x.getSortOrder() == null ? 0 : x.getSortOrder()).max().orElse(-1) + 1;
    }

    private FfmpegPort.Converted convertImage(byte[] imageData, String declaredContentType, int size) {
        if (!isSupportedImage(imageData, declaredContentType)) {
            throw ApiException.validation("sticker must be a PNG, WebP or GIF image");
        }
        int limitMb = settingsRepository.findByKey(SystemSetting.PLATFORM_KEY)
                .map(SystemSetting::getMaxUploadSizeMb)
                .orElse(SystemSetting.DEFAULT_MAX_UPLOAD_SIZE_MB);
        long limitBytes = Math.min(limitMb * 1024L * 1024L, MAX_STICKER_BYTES);
        if (imageData.length > limitBytes) {
            throw ApiException.payloadTooLarge("sticker exceeds max upload size of " + (limitBytes / (1024 * 1024)) + "MB");
        }
        try {
            return ffmpeg.imageToWebp(imageData, size);
        } catch (RuntimeException e) {
            throw ApiException.validation("invalid PNG, WebP or GIF image");
        }
    }

    /** #603: заменить картинку своего стикера: новый storageKey, rev+1, старый файл не удаляется (снапшоты в сообщениях). */
    @Transactional
    public Sticker replaceStickerImage(UUID currentUserId, UUID packId, UUID stickerId,
                                       byte[] imageData, String declaredContentType) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (!sticker.getPackId().equals(pack.getId()) || sticker.isDeleted()) {
            throw ApiException.notFound("sticker");
        }
        int size = StickerPack.EMOJI.equals(pack.getKind()) ? EMOJI_SIZE : STICKER_SIZE;
        FfmpegPort.Converted converted = convertImage(imageData, declaredContentType, size);
        String storageKey = "stickers/" + UUID.randomUUID() + ".webp";
        fileStorage.put(storageKey, new java.io.ByteArrayInputStream(converted.data()), converted.data().length);
        sticker.replaceContent(storageKey, converted.contentType(), converted.data().length, size, size);
        return repository.saveSticker(sticker);
    }

    /** #603: порядок стикеров своего пака; не вошедшие — после, в прежнем порядке; sortOrder = 0..n-1. */
    @Transactional
    public void reorderStickers(UUID currentUserId, UUID packId, List<UUID> stickerIds) {
        ownPackOr404(currentUserId, packId);
        if (stickerIds == null || stickerIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw ApiException.validation("stickerIds is required");
        }
        if (new java.util.HashSet<>(stickerIds).size() != stickerIds.size()) {
            throw ApiException.validation("stickerIds must not contain duplicates");
        }
        List<Sticker> current = repository.findStickersByPackId(packId);
        Map<UUID, Sticker> byId = new LinkedHashMap<>();
        for (Sticker st : current) byId.put(st.getId(), st);
        List<Sticker> ordered = new ArrayList<>();
        for (UUID id : stickerIds) {
            Sticker st = byId.get(id);
            if (st == null) throw ApiException.validation("sticker " + id + " is not in this pack");
            ordered.add(st);
        }
        for (Sticker st : current) if (!stickerIds.contains(st.getId())) ordered.add(st);
        for (int i = 0; i < ordered.size(); i++) ordered.get(i).setSortOrder(i);
        repository.saveStickers(ordered);
    }

    /** #457: null = не менять; только владелец. */
    @Transactional
    public Sticker updateSticker(UUID currentUserId, UUID packId, UUID stickerId,
                                 String name, List<String> emojis, List<String> keywords) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (!sticker.getPackId().equals(pack.getId()) || sticker.isDeleted()) {
            throw ApiException.notFound("sticker");
        }
        boolean emojiPack = StickerPack.EMOJI.equals(pack.getKind());
        String newName = name == null ? null : name.trim();
        if (newName != null) {
            validateName(newName);
            ensureNameUnique(repository.findStickersByPackId(packId), newName, stickerId);
        }
        List<String> newEmojis = emojis == null ? null : validateEmojis(emojis, emojiPack);
        List<String> newKeywords = keywords == null ? null : validateKeywords(keywords);
        sticker.updateMeta(newName, newEmojis, newKeywords);
        return repository.saveSticker(sticker);
    }

    static final int STICKER_SIZE = 512;
    static final int EMOJI_SIZE = 160;

    static final java.util.regex.Pattern NAME_PATTERN =
            java.util.regex.Pattern.compile("^[A-Za-zА-Яа-яЁё0-9_]{2,32}$");

    static void validateName(String name) {
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw ApiException.validation("name must be 2-32 characters: letters, digits or underscore");
        }
    }

    private static void ensureNameUnique(List<Sticker> existing, String name, UUID selfId) {
        for (Sticker s : existing) {
            if (s.isDeleted() || s.getId().equals(selfId) || s.getName() == null) continue;
            if (s.getName().equalsIgnoreCase(name)) {
                throw ApiException.validation("sticker name already used in this pack");
            }
        }
    }

    static List<String> validateEmojis(List<String> emojis, boolean required) {
        List<String> out = new ArrayList<>();
        for (String e : emojis) {
            if (e == null || e.isBlank()) continue;
            if (e.length() > 32) throw ApiException.validation("emoji must be at most 32 characters");
            out.add(e);
        }
        if (out.size() > 20) throw ApiException.validation("at most 20 emojis");
        if (required && out.isEmpty()) throw ApiException.validation("at least one emoji is required");
        return out;
    }

    static List<String> validateKeywords(List<String> keywords) {
        List<String> out = new ArrayList<>();
        if (keywords == null) return out;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String k : keywords) {
            if (k == null || k.isBlank()) continue;
            String t = k.trim();
            if (!NAME_PATTERN.matcher(t).matches()) {
                throw ApiException.validation("keyword must be 2-32 characters: letters, digits or underscore");
            }
            if (seen.add(t.toLowerCase(java.util.Locale.ROOT))) out.add(t);
        }
        if (out.size() > 20) throw ApiException.validation("at most 20 keywords");
        return out;
    }

    @Transactional
    public void removeSticker(UUID currentUserId, UUID packId, UUID stickerId) {
        StickerPack pack = ownPackOr404(currentUserId, packId);
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (!sticker.getPackId().equals(pack.getId())) {
            throw ApiException.notFound("sticker");
        }
        sticker.softDelete(Instant.now());
        repository.saveSticker(sticker);
        if (pack.getPreviewStickerId() != null && pack.getPreviewStickerId().equals(stickerId)) {
            pack.setPreviewStickerId(null);
            repository.savePack(pack);
        }
    }

    @Transactional(readOnly = true)
    public List<PackView> searchPacks(UUID currentUserId, String search) {
        return searchPacks(currentUserId, search, null);
    }

    @Transactional(readOnly = true)
    public List<PackView> searchPacks(UUID currentUserId, String search, String kind) {
        checkKind(kind);
        String fragment = search == null || search.isBlank() ? null : search.trim();
        Map<UUID, StickerPack> byId = new LinkedHashMap<>();
        for (StickerPack own : repository.findPacksByOwner(currentUserId)) {
            byId.put(own.getId(), own);
        }
        for (StickerPack pub : repository.findPublicPacks(fragment)) {
            byId.putIfAbsent(pub.getId(), pub);
        }
        return toViews(byId.values().stream().filter(p -> kindMatches(p, kind)).toList(), currentUserId);
    }

    @Transactional(readOnly = true)
    public PackDetail getPack(UUID currentUserId, UUID packId) {
        StickerPack pack = visiblePackOr404(currentUserId, packId);
        return new PackDetail(toView(pack, currentUserId), repository.findStickersByPackId(packId));
    }

    /** Публичный пак — любому, иначе только владельцу; повторная установка идемпотентна. */
    @Transactional
    public PackView installPack(UUID userId, UUID packId) {
        StickerPack pack = visiblePackOr404(userId, packId);
        if (repository.findUserPack(userId, packId).isEmpty()) {
            repository.saveUserPack(UserStickerPack.create(userId, packId, nextInstallSortOrder(userId)));
        }
        return toView(pack, userId);
    }

    @Transactional
    public void uninstallPack(UUID userId, UUID packId) {
        repository.findPackById(packId).orElseThrow(() -> ApiException.notFound("sticker pack"));
        repository.findUserPack(userId, packId).ifPresent(repository::deleteUserPack);
    }

    @Transactional(readOnly = true)
    public List<PackView> listMine(UUID userId) {
        return listMine(userId, null);
    }

    @Transactional(readOnly = true)
    public List<PackView> listMine(UUID userId, String kind) {
        checkKind(kind);
        // #313: паки и счётчики — пачкой (раньше 3 запроса на каждый установленный пак)
        List<UUID> order = repository.findUserPacks(userId).stream().map(UserStickerPack::getPackId).toList();
        Map<UUID, StickerPack> byId = new java.util.HashMap<>();
        for (StickerPack p : repository.findPacksByIds(order)) byId.put(p.getId(), p);
        List<StickerPack> packs = order.stream().map(byId::get)
                .filter(java.util.Objects::nonNull).filter(p -> !p.isDeleted()).filter(p -> kindMatches(p, kind)).toList();
        Map<UUID, Long> counts = repository.countStickersByPackIds(packs.stream().map(StickerPack::getId).toList());
        List<PackView> result = new ArrayList<>();
        for (StickerPack pack : packs) result.add(new PackView(pack, counts.getOrDefault(pack.getId(), 0L), true));
        return result;
    }

    /**
     * #700: стикер inline-результата бота: существует, не удалён, пак не удалён и доступен боту (пак бота,
     * публичный или установленный у бота). Установка у пользователя, отправляющего результат, не требуется.
     */
    @Transactional(readOnly = true)
    public StickerSnapshot resolveStickerForInline(UUID botId, UUID stickerId) {
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (sticker.isDeleted()) throw ApiException.notFound("sticker");
        StickerPack pack = repository.findPackById(sticker.getPackId())
                .orElseThrow(() -> ApiException.notFound("sticker pack"));
        if (pack.isDeleted()) throw ApiException.notFound("sticker pack");
        boolean available = pack.getOwnerId().equals(botId) || pack.isPublic()
                || repository.findUserPack(botId, pack.getId()).isPresent();
        if (!available) throw ApiException.notFound("sticker");
        return new StickerSnapshot(sticker.getId(), pack.getId(), sticker.getStorageKey(),
                sticker.getContentType(), sticker.getSizeBytes());
    }

    /** Для отправки: стикер не удалён, пак не удалён, пак свой или установлен у отправителя. */
    @Transactional(readOnly = true)
    public StickerSnapshot resolveStickerForSending(UUID userId, UUID stickerId) {
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (sticker.isDeleted()) {
            throw ApiException.notFound("sticker");
        }
        StickerPack pack = repository.findPackById(sticker.getPackId())
                .orElseThrow(() -> ApiException.notFound("sticker pack"));
        if (pack.isDeleted()) {
            throw ApiException.notFound("sticker pack");
        }
        boolean own = pack.getOwnerId().equals(userId);
        boolean installed = repository.findUserPack(userId, pack.getId()).isPresent();
        if (!own && !installed) {
            throw ApiException.forbidden("sticker pack is not installed in your profile");
        }
        return new StickerSnapshot(sticker.getId(), pack.getId(), sticker.getStorageKey(),
                sticker.getContentType(), sticker.getSizeBytes());
    }

    @Transactional(readOnly = true)
    public StickerContent getStickerContent(UUID currentUserId, UUID packId, UUID stickerId) {
        StickerPack pack = visiblePackOr404(currentUserId, packId);
        Sticker sticker = repository.findStickerById(stickerId)
                .orElseThrow(() -> ApiException.notFound("sticker"));
        if (!sticker.getPackId().equals(pack.getId()) || sticker.isDeleted()) {
            throw ApiException.notFound("sticker");
        }
        try {
            return new StickerContent(fileStorage.get(sticker.getStorageKey()), sticker.getContentType(), sticker.getSizeBytes());
        } catch (RuntimeException e) {
            throw ApiException.notFound("sticker");
        }
    }

    /** #313: список паков — счётчики одним group by, установленные — одним запросом. */
    private List<PackView> toViews(List<StickerPack> packs, UUID currentUserId) {
        if (packs.isEmpty()) return List.of();
        Map<UUID, Long> counts = repository.countStickersByPackIds(packs.stream().map(StickerPack::getId).toList());
        java.util.Set<UUID> installed = currentUserId == null ? java.util.Set.of()
                : repository.findUserPacks(currentUserId).stream().map(UserStickerPack::getPackId).collect(java.util.stream.Collectors.toSet());
        return packs.stream().map(p -> new PackView(p, counts.getOrDefault(p.getId(), 0L), installed.contains(p.getId()))).toList();
    }

    private PackView toView(StickerPack pack, UUID currentUserId) {
        return new PackView(pack, repository.countStickersByPackId(pack.getId()),
                currentUserId != null && repository.findUserPack(currentUserId, pack.getId()).isPresent());
    }

    private static void checkKind(String kind) {
        if (kind != null && !kind.isBlank() && !StickerPack.STICKER.equals(kind) && !StickerPack.EMOJI.equals(kind)) {
            throw ApiException.validation("kind must be STICKER or EMOJI");
        }
    }

    private static boolean kindMatches(StickerPack pack, String kind) {
        return kind == null || kind.isBlank() || kind.equals(pack.getKind());
    }

    /** #482: новый пак — в начало списка: min(sort_order) - 1 (0, если паков нет). */
    private int nextInstallSortOrder(UUID userId) {
        return repository.findUserPacks(userId).stream().mapToInt(UserStickerPack::getSortOrder).min().orElse(1) - 1;
    }

    /** #482: порядок установленных паков одного kind; не вошедшие в список — после, в прежнем порядке. */
    @Transactional
    public void reorderPacks(UUID userId, String kind, List<UUID> packIds) {
        if (kind == null || kind.isBlank()) {
            throw ApiException.validation("kind is required");
        }
        checkKind(kind);
        if (packIds == null || packIds.stream().anyMatch(java.util.Objects::isNull)) {
            throw ApiException.validation("packIds is required");
        }
        if (new java.util.HashSet<>(packIds).size() != packIds.size()) {
            throw ApiException.validation("packIds must not contain duplicates");
        }
        List<UserStickerPack> mine = repository.findUserPacks(userId);
        Map<UUID, StickerPack> byId = new java.util.HashMap<>();
        for (StickerPack p : repository.findPacksByIds(mine.stream().map(UserStickerPack::getPackId).toList())) {
            byId.put(p.getId(), p);
        }
        List<UserStickerPack> ofKind = mine.stream().filter(u -> {
            StickerPack p = byId.get(u.getPackId());
            return p != null && !p.isDeleted() && kind.equals(p.getKind());
        }).toList();
        Map<UUID, UserStickerPack> ofKindById = new LinkedHashMap<>();
        for (UserStickerPack u : ofKind) ofKindById.put(u.getPackId(), u);
        for (UUID id : packIds) {
            if (!ofKindById.containsKey(id)) {
                throw ApiException.validation("pack " + id + " is not installed or has another kind");
            }
        }
        List<UserStickerPack> ordered = new ArrayList<>();
        for (UUID id : packIds) ordered.add(ofKindById.get(id));
        for (UserStickerPack u : ofKind) if (!packIds.contains(u.getPackId())) ordered.add(u);
        for (int i = 0; i < ordered.size(); i++) {
            UserStickerPack u = ordered.get(i);
            u.setSortOrder(i);
            repository.saveUserPack(u);
        }
    }

    private StickerPack ownPackOr404(UUID currentUserId, UUID packId) {
        StickerPack pack = repository.findPackById(packId)
                .orElseThrow(() -> ApiException.notFound("sticker pack"));
        if (pack.isDeleted()) {
            throw ApiException.notFound("sticker pack");
        }
        if (!pack.getOwnerId().equals(currentUserId)) {
            throw ApiException.forbidden("only the pack owner can modify it");
        }
        return pack;
    }

    private StickerPack visiblePackOr404(UUID currentUserId, UUID packId) {
        StickerPack pack = repository.findPackById(packId)
                .orElseThrow(() -> ApiException.notFound("sticker pack"));
        if (pack.isDeleted()) {
            throw ApiException.notFound("sticker pack");
        }
        boolean visible = pack.isPublic()
                || pack.getOwnerId().equals(currentUserId)
                || (currentUserId != null && repository.findUserPack(currentUserId, packId).isPresent());
        if (!visible) {
            throw ApiException.notFound("sticker pack");
        }
        return pack;
    }

    /**
     * PNG, WebP, GIF или WebM по сигнатуре, иначе — по заявленному типу (#13: редактор на Android сохраняет
     * 512×512 WebP с прозрачностью; PNG оставлен для старых клиентов и API; GIF — анимированные стикеры).
     */
    static boolean isSupportedImage(byte[] data, String declaredContentType) {
        if (data != null && data.length >= PNG_SIGNATURE.length && matches(data, PNG_SIGNATURE)) return true;
        if (data != null && data.length >= 12 && matches(data, 0, RIFF) && matches(data, 8, WEBP)) return true;
        if (data != null && data.length >= GIF_SIGNATURE.length && matches(data, GIF_SIGNATURE)) return true;
        // WebM (видеостикеры VP9/VP8) — по сигнатуре EBML; конвертируется в анимированный WebP.
        if (data != null && data.length >= WEBM_SIGNATURE.length && matches(data, WEBM_SIGNATURE)) return true;
        if (declaredContentType != null) {
            String type = declaredContentType.toLowerCase(java.util.Locale.ROOT);
            return type.startsWith("image/png") || type.startsWith("image/webp") || type.startsWith("image/gif")
                    || type.startsWith("video/webm");
        }
        return false;
    }

    private static boolean matches(byte[] data, byte[] signature) {
        return matches(data, 0, signature);
    }

    private static boolean matches(byte[] data, int offset, byte[] signature) {
        for (int i = 0; i < signature.length; i++) {
            if (data[offset + i] != signature[i]) return false;
        }
        return true;
    }
}
