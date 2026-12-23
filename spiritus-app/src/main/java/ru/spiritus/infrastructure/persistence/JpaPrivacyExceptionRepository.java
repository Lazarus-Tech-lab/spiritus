package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.PrivacyExceptionJpaEntity;

import java.util.List;
import java.util.UUID;

/** #332: исключения приватности. */
public interface JpaPrivacyExceptionRepository extends JpaRepository<PrivacyExceptionJpaEntity, UUID> {
    List<PrivacyExceptionJpaEntity> findByOwnerIdAndSetting(UUID ownerId, String setting);

    @Modifying
    @Query("delete from PrivacyExceptionJpaEntity e where e.ownerId = :owner and e.setting = :setting")
    void deleteByOwnerAndSetting(@Param("owner") UUID ownerId, @Param("setting") String setting);
}
