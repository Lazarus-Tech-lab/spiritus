package ru.spiritus.web.dto;

import ru.spiritus.domain.ChatType;
import ru.spiritus.domain.InviteLink;

import java.time.Instant;
import java.util.UUID;

/** #30: DTO ссылок-приглашений. */
public final class InviteLinkDtos {
    private InviteLinkDtos() {}

    public record CreateInviteLinkRequest(Instant expiresAt, Integer usageLimit) {}

    public record InviteLinkResponse(UUID id, String token, Instant expiresAt, Integer usageLimit, int usageCount,
                                     boolean revoked, UUID createdBy, Instant createdAt) {
        public static InviteLinkResponse of(InviteLink l) {
            return new InviteLinkResponse(l.getId(), l.getToken(), l.getExpiresAt(), l.getUsageLimit(),
                    l.getUsageCount(), l.isRevoked(), l.getCreatedBy(), l.getCreatedAt());
        }
    }

    public record InviteLinkPreview(UUID chatId, ChatType type, String title, String avatarUrl,
                                    int participantsCount, boolean alreadyMember) {}
}
