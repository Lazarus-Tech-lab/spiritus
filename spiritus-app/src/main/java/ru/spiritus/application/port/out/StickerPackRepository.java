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
    long countStickersByPackId(UUID packId);

    UserStickerPack saveUserPack(UserStickerPack userPack);
    Optional<UserStickerPack> findUserPack(UUID userId, UUID packId);
    List<UserStickerPack> findUserPacks(UUID userId);
    long countUserPacks(UUID userId);
    void deleteUserPack(UserStickerPack userPack);
}
