package ru.spiritus.infrastructure.persistence;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.spiritus.infrastructure.persistence.entity.UserJpaEntity;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaUserRepository extends JpaRepository<UserJpaEntity, UUID> {
    Optional<UserJpaEntity> findByUsername(String username);
    @org.springframework.data.jpa.repository.Query("select u from UserJpaEntity u where lower(u.username) in :names")
    List<UserJpaEntity> findByLowerUsernameIn(@org.springframework.data.repository.query.Param("names") java.util.Collection<String> names);
    Optional<UserJpaEntity> findByUsernameIgnoreCase(String username);
    boolean existsByUsername(String username);

    /** #465: блокировка строки пользователя (SELECT … FOR UPDATE) — сериализует создание звонков одного абонента. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select u.id from UserJpaEntity u where u.id = :id")
    List<UUID> lockById(@Param("id") UUID id);

    @Query("select count(u) from UserJpaEntity u where u.kind = ru.spiritus.domain.UserKind.USER")
    long countHumans();

    /** #691: id людей (kind=USER) страницей по возрастанию id — для рассылки объявлений. */
    @Query("select u.id from UserJpaEntity u where u.kind = ru.spiritus.domain.UserKind.USER and u.id > :after order by u.id asc")
    List<UUID> findHumanIdsAfter(@Param("after") UUID after, Pageable pageable);

    @Query("""
            select u from UserJpaEntity u
            where lower(u.username) like :pattern escape '\\'
              and u.id <> :excludeId
              and u.kind = ru.spiritus.domain.UserKind.USER
            order by lower(u.username) asc, u.id asc
            """)
    List<UserJpaEntity> searchByPrefix(@Param("pattern") String pattern,
                                       @Param("excludeId") UUID excludeId,
                                       Pageable pageable);
}
