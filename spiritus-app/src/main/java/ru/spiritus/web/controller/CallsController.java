package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.TurnCredentialService;
import ru.spiritus.infrastructure.security.AuthenticatedUser;

/** #464: ICE-серверы (STUN/TURN) для WebRTC-звонков, эпик #425. */
@RestController
@RequestMapping("/api/calls")
@Tag(name = "Calls")
@SecurityRequirement(name = "bearerAuth")
public class CallsController {
    private final TurnCredentialService turn;

    public CallsController(TurnCredentialService turn) { this.turn = turn; }

    @GetMapping("/ice-servers")
    @Operation(summary = "iceServers для RTCPeerConnection: STUN + TURN с временной учёткой (TTL ttlSeconds); без настройки TURN — пустой список")
    public TurnCredentialService.IceServersResponse iceServers(@AuthenticationPrincipal AuthenticatedUser principal) {
        return turn.iceServers(principal.userId());
    }
}
