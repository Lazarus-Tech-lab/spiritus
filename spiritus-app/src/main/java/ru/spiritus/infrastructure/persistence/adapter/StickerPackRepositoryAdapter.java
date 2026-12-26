package ru.spiritus.infrastructure.persistence.adapter;

import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.StickerPackRepository;
import ru.spiritus.domain.Sticker;
import ru.spiritus.domain.StickerPack;
import ru.spiritus.domain.UserStickerPack;
import ru.spiritus.infrastructure.persistence.JpaStickerPackRepository;
import ru.spiritus.infrastructure.persistence.JpaStickerRepository;
import ru.spiritus.infrastructure.persistence.JpaUserStickerPackRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.StickerPackJpaEntity;
import ru.spiritus.infrastructure.persistence.entity.UserStickerPackJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class StickerPackRepositoryAdapter implements StickerPackRepository {
    private final JpaStickerPackRepository packs;
    private final JpaStickerRepository stickers;
    private final JpaUserStickerPackRepository userPacks;

    public StickerPackRepositoryAdapter(JpaStickerPackRepository packs, JpaStickerRepository stickers,
                                        JpaUserStickerPackRepository userPacks) {
        this.packs = packs;
        this.stickers = stickers;
        this.userPacks = userPacks;
    }

    @Override public StickerPack savePack(StickerPack pack) {
        return toPackDomain(packs.save(toPackEntity(pack)));
    }
    @Override public Optional<StickerPack> findPackById(UUID packId) {
        return packs.findById(packId).map(StickerPackRepositoryAdapter::toPackDomain);
    }
    @Override public List<StickerPack> findPublicPacks(String lowerSearchOrNull) {
        var rows = lowerSearchOrNull == null || lowerSearchOrNull.isBlank()
                ? packs.findByIsPublicTrueAndDeletedAtIsNullOrderByUpdatedAtDesc()
                : packs.findByIsPublicTrueAndDeletedAtIsNullAndTitleIsContainingIgnoreCaseOrderByUpdatedAtDesc(lowerSearchOrNull);
        return rows.stream().map(StickerPackRepositoryAdapter::toPackDomain).toList();
    }
    @Override public List<StickerPack> findPacksByOwner(UUID ownerId) {
        return packs.findByOwnerIdAndDeletedAtIsNull(ownerId).stream()
                .map(StickerPackRepositoryAdapter::toPackDomain).toList();
    }
    @Override public Sticker saveSticker(Sticker sticker) {
        return toStickerDomain(stickers.save(toStickerEntity(sticker)));
    }
    @Override public void saveStickers(List<Sticker> list) {
        stickers.saveAll(list.stream().map(StickerPackRepositoryAdapter::toStickerEntity).toList());
    }
    @Override public Optional<Sticker> findStickerById(UUID stickerId) {
        return stickers.findById(stickerId).map(StickerPackRepositoryAdapter::toStickerDomain);
    }
    @Override public List<Sticker> findStickersByPackId(UUID packId) {
        return stickers.findByPackIdAndDeletedAtIsNullOrderBySortOrderAscCreatedAtAsc(packId).stream()
                .map(StickerPackRepositoryAdapter::toStickerDomain).toList();
    }
    @Override public java.util.Map<UUID, Long> countStickersByPackIds(java.util.Collection<UUID> packIds) {
        java.util.Map<UUID, Long> out = new java.util.HashMap<>();
        if (packIds == null || packIds.isEmpty()) return out;
        for (Object[] row : stickers.countActiveByPackIds(packIds)) out.put((UUID) row[0], (Long) row[1]);
        return out;
    }
    @Override public List<StickerPack> findPacksByIds(java.util.Collection<UUID> packIds) {
        if (packIds == null || packIds.isEmpty()) return List.of();
        return packs.findAllById(packIds).stream().map(StickerPackRepositoryAdapter::toPackDomain).toList();
    }
    @Override public long countStickersByPackId(UUID packId) {
        return stickers.countByPackIdAndDeletedAtIsNull(packId);
    }
    @Override public UserStickerPack saveUserPack(UserStickerPack userPack) {
        return toUserPackDomain(userPacks.save(toUserPackEntity(userPack)));
    }
    @Override public Optional<UserStickerPack> findUserPack(UUID userId, UUID packId) {
        return userPacks.findByUserIdAndPackId(userId, packId).map(StickerPackRepositoryAdapter::toUserPackDomain);
    }
    @Override public List<UserStickerPack> findUserPacks(UUID userId) {
        return userPacks.findByUserIdOrderBySortOrderAscAddedAtAsc(userId).stream()
                .map(StickerPackRepositoryAdapter::toUserPackDomain).toList();
    }
    @Override public long countUserPacks(UUID userId) {
        return userPacks.countByUserId(userId);
    }
    @Override public void deleteUserPack(UserStickerPack userPack) {
        userPacks.deleteById(userPack.getId());
    }

    static StickerPackJpaEntity toPackEntity(StickerPack p) {
        return new StickerPackJpaEntity(p.getId(), p.getOwnerId(), p.getTitle(), p.getDescription(),
                p.getPreviewStickerId(), p.isPublic(), p.getCreatedAt(), p.getUpdatedAt(), p.getDeletedAt()).withKind(p.getKind());
    }
    static StickerPack toPackDomain(StickerPackJpaEntity e) {
        return new StickerPack(e.getId(), e.getOwnerId(), e.getTitle(), e.getDescription(),
                e.getPreviewStickerId(), e.isPublic(), e.getCreatedAt(), e.getUpdatedAt(), e.getDeletedAt()).withKind(e.getKind());
    }
    static StickerJpaEntity toStickerEntity(Sticker s) {
        return new StickerJpaEntity(s.getId(), s.getPackId(), s.getStorageKey(), s.getContentType(), s.getSizeBytes(),
                s.getWidth(), s.getHeight(), s.getEmoji(), s.getSortOrder(), s.getCreatedAt(), s.getDeletedAt())
                .withMeta(s.getName(), s.getEmojis(), s.getKeywords()).withRev(s.getRev());
    }
    static Sticker toStickerDomain(StickerJpaEntity e) {
        return new Sticker(e.getId(), e.getPackId(), e.getStorageKey(), e.getContentType(), e.getSizeBytes(),
                e.getWidth(), e.getHeight(), e.getEmoji(), e.getSortOrder(), e.getCreatedAt(), e.getDeletedAt(),
                e.getName(), e.getEmojis(), e.getKeywords()).withRev(e.getRev());
    }
    static UserStickerPackJpaEntity toUserPackEntity(UserStickerPack u) {
        return new UserStickerPackJpaEntity(u.getId(), u.getUserId(), u.getPackId(), u.getSortOrder(), u.getAddedAt());
    }
    static UserStickerPack toUserPackDomain(UserStickerPackJpaEntity e) {
        return new UserStickerPack(e.getId(), e.getUserId(), e.getPackId(), e.getSortOrder(), e.getAddedAt());
    }
}
