package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.ReleaseNoteDeliveryJpaEntity;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface JpaReleaseNoteDeliveryRepository
        extends JpaRepository<ReleaseNoteDeliveryJpaEntity, ReleaseNoteDeliveryJpaEntity.Key> {
    @Query("select distinct e.version from ReleaseNoteDeliveryJpaEntity e where e.userId = :userId")
    List<String> versionsOf(@Param("userId") UUID userId);

    @Modifying
    @Query("delete from ReleaseNoteDeliveryJpaEntity e where e.userId = :userId and e.platform = :platform and e.version in :versions")
    int deleteVersions(@Param("userId") UUID userId, @Param("platform") String platform, @Param("versions") Collection<String> versions);
}
