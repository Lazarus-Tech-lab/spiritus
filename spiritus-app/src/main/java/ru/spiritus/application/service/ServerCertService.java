package ru.spiritus.application.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.Optional;

/**
 * #694: публичный сертификат сервера (смонтирован в контейнер только файлом server.crt, без ключа). Любая проблема —
 * не обычный файл (docker создаёт каталог на месте отсутствующего источника), нечитаем, не PEM — трактуется как
 * «сертификата нет»: ни падений, ни строки про сертификат.
 */
@Service
public class ServerCertService {
    private static final Logger log = LoggerFactory.getLogger(ServerCertService.class);
    private static final long MAX_BYTES = 64 * 1024;
    private static final String BEGIN = "-----BEGIN CERTIFICATE-----";

    private final Path path;
    private final String publicUrl;

    public ServerCertService(@Value("${spiritus.bots.server-cert-path:/etc/spiritus/server.crt}") String path,
                             @Value("${spiritus.public-url:}") String publicUrl) {
        this.path = Path.of(path);
        this.publicUrl = publicUrl == null ? "" : publicUrl.trim().replaceAll("/+$", "");
    }

    /** PEM-текст сертификата или empty. */
    public Optional<String> pem() {
        try {
            if (!Files.isRegularFile(path) || !Files.isReadable(path) || Files.size(path) > MAX_BYTES) return Optional.empty();
            String text = Files.readString(path, StandardCharsets.UTF_8);
            if (!text.contains(BEGIN)) return Optional.empty();
            return Optional.of(text);
        } catch (Exception e) {
            log.debug("server cert unavailable: {}", e.toString());
            return Optional.empty();
        }
    }

    /** SHA-256 отпечаток первого сертификата в формате «AB:CD:…» или empty. */
    public Optional<String> fingerprint() {
        return pem().flatMap(text -> {
            try {
                X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());
                return Optional.of(HexFormat.ofDelimiter(":").withUpperCase().formatHex(digest));
            } catch (Exception e) {
                return Optional.empty();
            }
        });
    }

    /** Ссылка на скачивание сертификата (без адреса сервера в настройках — с подстановкой-подсказкой). */
    public String downloadUrl() {
        return (publicUrl.isEmpty() ? "https://<адрес сервера>" : publicUrl) + "/api/server-cert.pem";
    }

    /** Блок текста для сообщения бота; пустая строка, если сертификата нет. */
    public String messageBlock() {
        return fingerprint().map(fp -> "\n\nСертификат сервера (SHA-256):\n`" + fp + "`\nСкачать: " + downloadUrl()).orElse("");
    }
}
