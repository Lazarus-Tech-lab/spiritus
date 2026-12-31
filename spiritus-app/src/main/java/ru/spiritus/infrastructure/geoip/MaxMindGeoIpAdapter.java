package ru.spiritus.infrastructure.geoip;

import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.model.CityResponse;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.GeoIpPort;

import java.io.File;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;

/**
 * #691: офлайн-GeoIP по базе MMDB (DB-IP City Lite, CC BY 4.0), путь — {@code spiritus.geoip.db-path}.
 * Файла нет, адрес приватный/loopback, адрес не найден или любая ошибка — {@code Optional.empty()}.
 */
@Component
public class MaxMindGeoIpAdapter implements GeoIpPort {
    private static final Logger log = LoggerFactory.getLogger(MaxMindGeoIpAdapter.class);

    private final DatabaseReader reader;

    public MaxMindGeoIpAdapter(@Value("${spiritus.geoip.db-path:}") String dbPath) {
        DatabaseReader r = null;
        if (dbPath != null && !dbPath.isBlank()) {
            File file = new File(dbPath);
            if (file.isFile()) {
                try {
                    r = new DatabaseReader.Builder(file).locales(List.of("ru", "en")).build();
                } catch (Exception e) {
                    log.warn("GeoIP: не удалось открыть базу {}: {}", dbPath, e.getMessage());
                }
            } else {
                log.info("GeoIP: базы {} нет — место входа в уведомлениях не указывается", dbPath);
            }
        }
        this.reader = r;
    }

    @Override
    public Optional<Place> lookup(String ip) {
        if (reader == null) return Optional.empty();
        InetAddress address = parseLiteral(ip);
        if (address == null || isPrivate(address)) return Optional.empty();
        try {
            Optional<CityResponse> response = reader.tryCity(address);
            if (response.isEmpty()) return Optional.empty();
            String city = response.get().getCity() == null ? null : response.get().getCity().getName();
            String country = response.get().getCountry() == null ? null : response.get().getCountry().getName();
            if ((city == null || city.isBlank()) && (country == null || country.isBlank())) return Optional.empty();
            return Optional.of(new Place(blankToNull(city), blankToNull(country)));
        } catch (Exception e) {
            log.debug("GeoIP: lookup {} не удался: {}", ip, e.getMessage());
            return Optional.empty();
        }
    }

    /** Только IP-литералы: {@code InetAddress.getByName} на произвольной строке делает DNS-запрос. */
    static InetAddress parseLiteral(String ip) {
        if (ip == null) return null;
        String s = ip.trim();
        if (s.isEmpty() || s.length() > 45) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == '.' || c == ':';
            if (!ok) return null;
        }
        try {
            return InetAddress.getByName(s);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean isPrivate(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) return true;
        byte[] b = a.getAddress();
        if (b.length == 16) return (b[0] & 0xfe) == 0xfc; // fc00::/7 (ULA)
        return b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64; // 100.64.0.0/10 (CGNAT)
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

    @PreDestroy
    void close() {
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
    }
}
