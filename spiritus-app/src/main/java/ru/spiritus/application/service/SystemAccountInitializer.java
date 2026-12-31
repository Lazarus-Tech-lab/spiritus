package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.port.out.UserRepository;
import ru.spiritus.domain.SystemAccount;
import ru.spiritus.domain.SystemRole;
import ru.spiritus.domain.User;
import ru.spiritus.domain.UserKind;

import java.io.InputStream;
import java.time.Instant;

/**
 * #691: при старте гарантирует системный аккаунт @spiritus (на Postgres его создаёт миграция, в тестах на H2 — этот класс)
 * и кладёт аватарку из classpath в FileStorage, если её ещё нет.
 */
@Component
public class SystemAccountInitializer {
    private static final Logger log = LoggerFactory.getLogger(SystemAccountInitializer.class);
    private static final String AVATAR_RESOURCE = "system/spiritus-avatar.png";

    private final UserRepository users;
    private final FileStorage storage;

    public SystemAccountInitializer(UserRepository users, FileStorage storage) {
        this.users = users;
        this.storage = storage;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try {
            ensure();
        } catch (RuntimeException e) {
            log.warn("не удалось инициализировать системный аккаунт: {}", e.toString());
        }
    }

    void ensure() {
        User user = users.findById(SystemAccount.ID).orElse(null);
        if (user == null) {
            Instant now = Instant.now();
            user = users.save(new User(SystemAccount.ID, SystemAccount.USERNAME, SystemAccount.DISPLAY_NAME,
                    SystemAccount.PASSWORD_HASH, SystemRole.USER, null, null, null, now, now).withKind(UserKind.SYSTEM));
        }
        if (user.getAvatarStorageKey() == null && putAvatar()) {
            user.setAvatarStorageKey(SystemAccount.AVATAR_KEY);
            users.save(user);
        }
    }

    private boolean putAvatar() {
        ClassPathResource res = new ClassPathResource(AVATAR_RESOURCE);
        if (!res.exists()) return false;
        try {
            if (!storageHasAvatar()) {
                try (InputStream in = res.getInputStream()) {
                    storage.put(SystemAccount.AVATAR_KEY, in, res.contentLength());
                }
            }
            return true;
        } catch (Exception e) {
            log.warn("не удалось сохранить аватарку системного аккаунта: {}", e.toString());
            return false;
        }
    }

    private boolean storageHasAvatar() {
        try (InputStream in = storage.get(SystemAccount.AVATAR_KEY)) {
            return in != null;
        } catch (Exception e) {
            return false;
        }
    }
}
