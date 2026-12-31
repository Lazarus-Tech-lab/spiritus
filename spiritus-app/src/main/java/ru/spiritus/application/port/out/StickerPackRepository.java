package ru.spiritus.application.port.out;

import ru.spiritus.domain.Sticker;
import ru.spiritus.domain.StickerPack;
import ru.spiritus.domain.UserStickerPack;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Порт: StickerPackRepository (arch_repo_stickerpack) — паки, стикеры, установки. */
public interface StickerPackRepository {
    StickerPack savePack(StickerPack pack);
    Optional<StickerPack> findPackById(UUID packId);
    List<StickerPack> findPublicPacks(String lowerSearchOrNull);
    List<StickerPack> findPacksByOwner(UUID ownerId);

    Sticker saveSticker(Sticker sticker);
    Optional<Sticker> findStickerById(UUID stickerId);
    List<Sticker> findStickersByPackId(UUID packId);
    /** #603: сохранить стикеры пачкой (порядок). */
    default void saveStickers(List<Sticker> stickers) { stickers.forEach(this::saveSticker); }
    long countStickersByPackId(UUID packId);
    /** #313: число неудалённых стикеров по пакам — одним group by. */
    default java.util.Map<UUID, Long> countStickersByPackIds(java.util.Collection<UUID> packIds) {
        java.util.Map<UUID, Long> out = new java.util.HashMap<>();
        for (UUID id : packIds) out.put(id, countStickersByPackId(id));
        return out;
    }
    /** #313: паки по id — одним запросом. */
    default List<StickerPack> findPacksByIds(java.util.Collection<UUID> packIds) {
        return packIds.stream().map(this::findPackById).flatMap(Optional::stream).toList();
    }

    UserStickerPack saveUserPack(UserStickerPack userPack);
    Optional<UserStickerPack> findUserPack(UUID userId, UUID packId);
    List<UserStickerPack> findUserPacks(UUID userId);
    long countUserPacks(UUID userId);
    void deleteUserPack(UserStickerPack userPack);
}
