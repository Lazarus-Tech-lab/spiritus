package ru.spiritus.web.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import ru.spiritus.application.service.ServerCertService;

import java.nio.charset.StandardCharsets;

/** #694: публичный сертификат сервера (без авторизации) — чтобы владелец бота мог сверить отпечаток. */
@RestController
@Tag(name = "Server")
public class ServerCertController {
    private final ServerCertService cert;

    public ServerCertController(ServerCertService cert) { this.cert = cert; }

    @GetMapping("/api/server-cert.pem")
    @Operation(summary = "#694: сертификат сервера в PEM; 404, если не настроен")
    public ResponseEntity<byte[]> get() {
        return cert.pem()
                .map(p -> ResponseEntity.ok().header("Content-Type", "application/x-pem-file")
                        .header("Content-Disposition", "inline; filename=\"server-cert.pem\"")
                        .body(p.getBytes(StandardCharsets.UTF_8)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
