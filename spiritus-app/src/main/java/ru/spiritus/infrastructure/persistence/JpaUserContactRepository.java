package ru.spiritus.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.UserContactJpaEntity;

import java.util.List;
import java.util.UUID;

/** #504: контакты пользователя. */
public interface JpaUserContactRepository extends JpaRepository<UserContactJpaEntity, UserContactJpaEntity.Key> {
    @Query("select c.contactId from UserContactJpaEntity c where c.ownerId = :ownerId")
    List<UUID> findContactIds(@Param("ownerId") UUID ownerId);

    @Modifying
    @Query("delete from UserContactJpaEntity c where c.ownerId = :ownerId and c.contactId = :contactId")
    void deleteByPair(@Param("ownerId") UUID ownerId, @Param("contactId") UUID contactId);
}
