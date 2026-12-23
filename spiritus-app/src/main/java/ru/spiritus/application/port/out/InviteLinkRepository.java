package ru.spiritus.application.port.out;

import ru.spiritus.domain.InviteLink;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** #30: ссылки-приглашения. */
public interface InviteLinkRepository {
    InviteLink save(InviteLink link);
    Optional<InviteLink> findByToken(String token);
    Optional<InviteLink> findByIdAndChatId(UUID id, UUID chatId);
    List<InviteLink> findByChatId(UUID chatId);
    /** Отзыв; идемпотентно. */
    void revoke(UUID id, Instant now);
    /** Атомарно +1 к usage_count, только если ссылка ещё действует; false — исчерпана/истекла/отозвана. */
    boolean tryConsume(UUID id, Instant now);
}
