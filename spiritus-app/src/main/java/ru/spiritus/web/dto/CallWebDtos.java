package ru.spiritus.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** DTO звонков 1:1 (#465). */
public final class CallWebDtos {
    private CallWebDtos() {}

    /** POST /api/calls. */
    public record StartRequest(@NotNull UUID chatId, Boolean video) {}

    /** POST /api/calls/{id}/hangup; reason — только "FAILED" (технический сбой), иначе игнорируется. */
    public record HangupRequest(String reason) {}

    public record SdpRequest(@NotBlank String sdp) {}

    public record IceRequest(@NotBlank String candidate, String sdpMid, Integer sdpMLineIndex) {}

    /**
     * direction — IN | OUT относительно зрителя; state — RINGING | ACTIVE | ENDED; reason — при ENDED
     * (DECLINED|CANCELLED|MISSED|BUSY|COMPLETED|FAILED); durationSec — длительность разговора (0, если не отвечали);
     * peer — профиль собеседника (в истории и GET; в ответах переходов null).
     */
    public record CallResponse(UUID id, UUID chatId, UUID peerUserId, String direction, String state, String reason,
                               boolean video, Instant createdAt, Instant answeredAt, Instant endedAt, long durationSec,
                               UserWebDtos.UserResponse peer) {}

    public record CallPage(List<CallResponse> items, String nextCursor) {}

    /** GET/PUT /api/users/me/privacy/calls: EVERYONE | CONTACTS | NOBODY. */
    public record CallsPrivacy(@NotBlank String mode) {}
}
