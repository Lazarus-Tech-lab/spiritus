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
    Optional<UserJpaEntity> findByUsernameIgnoreCase(String username);
    boolean existsByUsername(String username);

    @Query("""
            select u from UserJpaEntity u
            where lower(u.username) like :pattern escape '\\'
              and u.id <> :excludeId
            order by lower(u.username) asc, u.id asc
            """)
    List<UserJpaEntity> searchByPrefix(@Param("pattern") String pattern,
                                       @Param("excludeId") UUID excludeId,
                                       Pageable pageable);
}
