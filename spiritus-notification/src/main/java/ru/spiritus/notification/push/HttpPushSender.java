package ru.spiritus.notification.push;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.spiritus.notification.port.out.PushSender;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * HTTP-отправка push-.ping (UnifiedPush): POST {"chatId","messageId"} на endpoint дистрибьютора.
 * Сбой пуша никогда не бросается наружу — консюмер не должен падать из-за мёртвого endpoint'а (#11).
 */
@Component
public class HttpPushSender implements PushSender {
    private static final Logger log = LoggerFactory.getLogger(HttpPushSender.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @Override
    public void send(String endpointUrl, UUID chatId, UUID messageId) {
        try {
            String body = "{\"chatId\":\"" + chatId + "\",\"messageId\":\"" + messageId + "\"}";
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpointUrl))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            client.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .orTimeout(REQUEST_TIMEOUT.toSeconds() + CONNECT_TIMEOUT.toSeconds(), TimeUnit.SECONDS)
                    .whenComplete((response, error) -> {
                        if (error != null) {
                            log.debug("push ping failed to {}: {}", endpointUrl, error.toString());
                        } else if (response.statusCode() >= 400) {
                            log.debug("push ping to {} answered {}", endpointUrl, response.statusCode());
                        }
                    });
        } catch (Exception e) {
            log.warn("push ping to {} could not be sent: {}", endpointUrl, e.toString());
        }
    }
}