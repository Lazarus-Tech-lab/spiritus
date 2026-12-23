package ru.spiritus.application.port.out;

import ru.spiritus.domain.UserPhoto;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #331: фото профиля (история и публичное фото). */
public interface UserPhotoRepository {
    /** Фото вида [kind], новые первыми. */
    List<UserPhoto> findByUser(UUID userId, String kind);
    Optional<UserPhoto> findById(UUID id);
    UserPhoto save(UserPhoto photo);
    void delete(UUID id);
}
