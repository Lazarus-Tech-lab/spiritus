package ru.spiritus.notification.persistence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import ru.spiritus.notification.port.out.LastSeenWriter;

import java.time.Instant;
import java.util.UUID;

@Repository
public class UserLastSeenAdapter implements LastSeenWriter {
    private static final Logger log = LoggerFactory.getLogger(UserLastSeenAdapter.class);
    private final JpaUserRepository users;

    public UserLastSeenAdapter(JpaUserRepository users) { this.users = users; }

    @Override
    @Transactional
    public void markSeen(UUID userId, Instant when) {
        users.findById(userId).ifPresentOrElse(user -> {
            user.setLastSeenAt(when);
            users.save(user);
        }, () -> log.debug("lastSeenAt skipped: user {} not found", userId));
    }
}
