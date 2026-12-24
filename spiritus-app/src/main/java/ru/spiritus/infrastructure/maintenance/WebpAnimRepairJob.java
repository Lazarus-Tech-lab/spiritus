package ru.spiritus.infrastructure.maintenance;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.service.WebpAnimRepair;
import ru.spiritus.infrastructure.persistence.JpaAttachmentRepository;
import ru.spiritus.infrastructure.persistence.JpaMaintenanceMarkerRepository;
import ru.spiritus.infrastructure.persistence.JpaStickerRepository;
import ru.spiritus.infrastructure.persistence.entity.MaintenanceMarkerJpaEntity;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * #511: разовая фоновая починка «шлейфящих» анимированных WebP-стикеров (ставит no-blend в ANMF на месте ключа).
 * Запускается в отдельном потоке (не блокирует старт), после завершения пишет маркер. Идемпотентна.
 * Снапшоты kind=STICKER берутся без фильтра SECRET: зашифрованные данные не RIFF, repair возвращает null и их не трогает.
 */
@Component
public class WebpAnimRepairJob implements ApplicationRunner {
    public static final String MARKER = "webp-anim-repair-v1";
    private static final Logger log = LoggerFactory.getLogger(WebpAnimRepairJob.class);
    private static final int BATCH = 100;

    private final JpaStickerRepository stickers;
    private final JpaAttachmentRepository attachments;
    private final JpaMaintenanceMarkerRepository markers;
    private final FileStorage storage;

    public WebpAnimRepairJob(JpaStickerRepository stickers, JpaAttachmentRepository attachments,
                             JpaMaintenanceMarkerRepository markers, FileStorage storage) {
        this.stickers = stickers;
        this.attachments = attachments;
        this.markers = markers;
        this.storage = storage;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (markers.existsById(MARKER)) return;
        Thread t = new Thread(() -> {
            try {
                repairAll();
                markers.save(new MaintenanceMarkerJpaEntity(MARKER, Instant.now()));
            } catch (RuntimeException e) {
                log.warn("webp anim repair failed, will retry on next start: {}", e.getMessage());
            }
        }, "webp-anim-repair");
        t.setDaemon(true);
        t.start();
    }

    /** @return число починенных файлов (стикеры + отдельные ключи снапшотов). */
    public int repairAll() {
        int fixedStickers = 0;
        Set<String> seenKeys = new HashSet<>();
        int page = 0;
        while (true) {
            var res = stickers.findByContentType("image/webp", PageRequest.of(page++, BATCH, Sort.by("id")));
            for (var s : res.getContent()) {
                seenKeys.add(s.getStorageKey());
                try {
                    if (repairKey(s.getStorageKey())) {
                        stickers.bumpRev(s.getId());
                        fixedStickers++;
                    }
                } catch (RuntimeException e) {
                    log.warn("webp anim repair: sticker {} skipped: {}", s.getId(), e.getMessage());
                }
            }
            if (!res.hasNext()) break;
        }
        int fixedSnapshots = 0;
        for (String key : attachments.findStickerSnapshotWebpKeys()) {
            if (key == null || !seenKeys.add(key)) continue;
            try {
                if (repairKey(key)) fixedSnapshots++;
            } catch (RuntimeException e) {
                log.warn("webp anim repair: snapshot {} skipped: {}", key, e.getMessage());
            }
        }
        log.info("webp anim repair: fixed stickers={}, snapshot files={}", fixedStickers, fixedSnapshots);
        return fixedStickers + fixedSnapshots;
    }

    private boolean repairKey(String key) {
        byte[] data;
        try (InputStream in = storage.get(key)) {
            data = in.readAllBytes();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        byte[] fixed = WebpAnimRepair.repair(data);
        if (fixed == null) return false;
        storage.put(key, new ByteArrayInputStream(fixed), fixed.length);
        return true;
    }
}
