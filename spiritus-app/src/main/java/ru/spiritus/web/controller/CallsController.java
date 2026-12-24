package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.exception.ApiException;
import ru.spiritus.application.service.CallService;
import ru.spiritus.application.service.TurnCredentialService;
import ru.spiritus.application.service.UserService;
import ru.spiritus.domain.Call;
import ru.spiritus.infrastructure.security.AuthenticatedUser;
import ru.spiritus.web.dto.CallWebDtos;
import ru.spiritus.web.mapper.ApiMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** #464: ICE-серверы; #465: звонки 1:1 (состояние, сигналинг SDP/ICE, история), эпик #425. */
@RestController
@RequestMapping("/api/calls")
@Tag(name = "Calls")
@SecurityRequirement(name = "bearerAuth")
public class CallsController {
    private final TurnCredentialService turn;
    private final CallService calls;
    private final UserService userService;
    private final ApiMapper mapper;

    public CallsController(TurnCredentialService turn, CallService calls, UserService userService, ApiMapper mapper) {
        this.turn = turn;
        this.calls = calls;
        this.userService = userService;
        this.mapper = mapper;
    }

    @GetMapping("/ice-servers")
    @Operation(summary = "iceServers для RTCPeerConnection: STUN + TURN с временной учёткой (TTL ttlSeconds); без настройки TURN — пустой список")
    public TurnCredentialService.IceServersResponse iceServers(@AuthenticationPrincipal AuthenticatedUser principal) {
        return turn.iceServers(principal.userId());
    }

    @PostMapping
    @Operation(summary = "Позвонить в DIRECT-чате: 201 RINGING (или сразу ENDED/BUSY); 400 err_call_not_direct, 403 err_call_privacy")
    public ResponseEntity<CallWebDtos.CallResponse> start(@AuthenticationPrincipal AuthenticatedUser principal,
                                                          @Valid @RequestBody CallWebDtos.StartRequest r) {
        Call c = calls.start(principal.userId(), session(principal), r.chatId(), Boolean.TRUE.equals(r.video()));
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(c, principal.userId(), null));
    }

    @PostMapping("/{id}/accept")
    @Operation(summary = "Принять звонок (получатель): RINGING → ACTIVE; 409 err_call_answered_elsewhere / err_call_state")
    public CallWebDtos.CallResponse accept(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return toResponse(calls.accept(principal.userId(), session(principal), id), principal.userId(), null);
    }

    @PostMapping("/{id}/decline")
    @Operation(summary = "Отклонить входящий (получатель): ENDED/DECLINED; повтор идемпотентен")
    public CallWebDtos.CallResponse decline(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        return toResponse(calls.decline(principal.userId(), id), principal.userId(), null);
    }

    @PostMapping("/{id}/hangup")
    @Operation(summary = "Завершить (любой участник): RINGING → CANCELLED/DECLINED, ACTIVE → COMPLETED; reason=FAILED → FAILED; идемпотентно")
    public CallWebDtos.CallResponse hangup(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id,
                                           @RequestBody(required = false) CallWebDtos.HangupRequest r) {
        boolean failed = r != null && r.reason() != null && "FAILED".equalsIgnoreCase(r.reason().trim());
        return toResponse(calls.hangup(principal.userId(), id, failed), principal.userId(), null);
    }

    @PostMapping("/{id}/offer")
    @Operation(summary = "SDP offer (звонящий, только ACTIVE) — уходит лишь устройству, принявшему звонок")
    public ResponseEntity<Void> offer(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id,
                                      @Valid @RequestBody CallWebDtos.SdpRequest r) {
        calls.signal(principal.userId(), session(principal), id,
                new CallService.Signal(CallService.SignalKind.OFFER, r.sdp(), null, null, null));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/answer")
    @Operation(summary = "SDP answer (получатель, только ACTIVE) — уходит устройству звонящего")
    public ResponseEntity<Void> answer(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id,
                                       @Valid @RequestBody CallWebDtos.SdpRequest r) {
        calls.signal(principal.userId(), session(principal), id,
                new CallService.Signal(CallService.SignalKind.ANSWER, r.sdp(), null, null, null));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/ice")
    @Operation(summary = "ICE-кандидат собеседнику (только ACTIVE)")
    public ResponseEntity<Void> ice(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id,
                                    @Valid @RequestBody CallWebDtos.IceRequest r) {
        calls.signal(principal.userId(), session(principal), id,
                new CallService.Signal(CallService.SignalKind.ICE, null, r.candidate(), r.sdpMid(), r.sdpMLineIndex()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/video")
    @Operation(summary = "Отметить, что в звонке включалась камера (бабл итога станет «видеозвонком»)")
    public ResponseEntity<Void> video(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        calls.markVideo(principal.userId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @Operation(summary = "История звонков: новые сверху, cursor/limit (≤100)")
    public CallWebDtos.CallPage history(@AuthenticationPrincipal AuthenticatedUser principal,
                                        @RequestParam(required = false) String cursor,
                                        @RequestParam(defaultValue = "30") int limit) {
        CallService.Page page = calls.history(principal.userId(), cursor, limit);
        Map<UUID, UserService.ProfileView> peers = userService.getProfileViews(page.items().stream()
                .map(c -> c.peerOf(principal.userId())).distinct().toList());
        List<CallWebDtos.CallResponse> items = page.items().stream()
                .map(c -> toResponse(c, principal.userId(), peers.get(c.peerOf(principal.userId())))).toList();
        return new CallWebDtos.CallPage(items, page.nextCursor());
    }

    @GetMapping("/active")
    @Operation(summary = "Мой текущий звонок (RINGING/ACTIVE) для догона после рестарта или потери SSE; 204 — нет")
    public ResponseEntity<CallWebDtos.CallResponse> active(@AuthenticationPrincipal AuthenticatedUser principal) {
        return calls.active(principal.userId())
                .map(c -> ResponseEntity.ok(toResponse(c, principal.userId(), peer(c, principal.userId()))))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Звонок по id (только участнику)")
    public CallWebDtos.CallResponse get(@AuthenticationPrincipal AuthenticatedUser principal, @PathVariable UUID id) {
        Call c = calls.get(principal.userId(), id);
        return toResponse(c, principal.userId(), peer(c, principal.userId()));
    }

    private UserService.ProfileView peer(Call c, UUID viewer) {
        return userService.getProfileView(c.peerOf(viewer));
    }

    private static UUID session(AuthenticatedUser principal) {
        if (principal.sessionId() == null) throw ApiException.unauthorized("session is required for calls");
        return principal.sessionId();
    }

    private CallWebDtos.CallResponse toResponse(Call c, UUID viewer, UserService.ProfileView peer) {
        return new CallWebDtos.CallResponse(c.getId(), c.getChatId(), c.peerOf(viewer),
                c.getCallerId().equals(viewer) ? "OUT" : "IN", c.getState().name(),
                c.getReason() == null ? null : c.getReason().name(),
                c.isVideo() || c.isVideoUsed(), c.getCreatedAt(), c.getAnsweredAt(), c.getEndedAt(), c.durationSec(),
                peer == null ? null : mapper.toUserResponse(peer));
    }
}
