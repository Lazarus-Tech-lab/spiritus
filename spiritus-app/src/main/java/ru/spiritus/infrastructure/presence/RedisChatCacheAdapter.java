package ru.spiritus.infrastructure.presence;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;
import ru.spiritus.application.port.out.ChatCachePort;

import java.util.UUID;

/** Инвалидация кэша списка чатов (chat-list:{userId}) в Redis. */
@Repository
public class RedisChatCacheAdapter implements ChatCachePort {
    private static final Logger log = LoggerFactory.getLogger(RedisChatCacheAdapter.class);
    private final StringRedisTemplate redis;

    public RedisChatCacheAdapter(StringRedisTemplate redis) { this.redis = redis; }

    @Override
    public void invalidateChatList(UUID userId) {
        try {
            redis.delete("chat-list:" + userId);
        } catch (RuntimeException e) {
            log.warn("chat list cache invalidation failed for {}: {}", userId, e.getMessage());
        }
    }
}
