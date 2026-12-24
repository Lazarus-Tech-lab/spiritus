package ru.spiritus.application.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * #464: временные учётки coturn по общему секрету (use-auth-secret, TURN REST API).
 * username = «unix-время-истечения:userId», credential = base64(HMAC-SHA1(secret, username)).
 */
@Service
public class TurnCredentialService {
    public record IceServer(List<String> urls, String username, String credential) {}
    public record IceServersResponse(List<IceServer> iceServers, long ttlSeconds) {}

    private final String secret;
    private final String host;
    private final long ttlSeconds;
    private final Clock clock;

    @Autowired
    public TurnCredentialService(@Value("${spiritus.turn.secret:}") String secret,
                                 @Value("${spiritus.turn.host:}") String host,
                                 @Value("${spiritus.turn.ttl-seconds:3600}") long ttlSeconds) {
        this(secret, host, ttlSeconds, Clock.systemUTC());
    }

    TurnCredentialService(String secret, String host, long ttlSeconds, Clock clock) {
        this.secret = secret == null ? "" : secret.trim();
        this.host = host == null ? "" : host.trim();
        this.ttlSeconds = ttlSeconds;
        this.clock = clock;
    }

    /** Без TURN_SECRET и TURN_EXTERNAL_IP relay не выдаём — пустой список (клиент идёт без ICE-серверов). */
    public IceServersResponse iceServers(UUID userId) {
        List<IceServer> servers = new ArrayList<>();
        if (!secret.isEmpty() && !host.isEmpty()) {
            String username = (clock.instant().getEpochSecond() + ttlSeconds) + ":" + userId;
            String credential = sign(username);
            servers.add(new IceServer(List.of("stun:" + host + ":3478"), null, null));
            servers.add(new IceServer(List.of(
                    "turn:" + host + ":3478?transport=udp",
                    "turn:" + host + ":3478?transport=tcp",
                    "turns:" + host + ":5349?transport=tcp"), username, credential));
        }
        return new IceServersResponse(servers, ttlSeconds);
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC недоступен", e);
        }
    }
}
