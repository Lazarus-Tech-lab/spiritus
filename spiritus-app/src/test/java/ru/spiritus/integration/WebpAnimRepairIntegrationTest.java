package ru.spiritus.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import ru.spiritus.application.port.out.FileStorage;
import ru.spiritus.application.service.WebpAnimRepairTest;
import ru.spiritus.infrastructure.maintenance.WebpAnimRepairJob;
import ru.spiritus.infrastructure.persistence.JpaStickerRepository;
import ru.spiritus.infrastructure.persistence.entity.StickerJpaEntity;

import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** #511: починка шлейфящего стикера в хранилище: файл без blend, rev=1, повтор ничего не меняет. */
@SpringBootTest
@ActiveProfiles("test")
class WebpAnimRepairIntegrationTest {
    @Autowired WebpAnimRepairJob job;
    @Autowired JpaStickerRepository stickers;
    @Autowired FileStorage storage;

    private byte[] read(String key) throws Exception {
        try (var in = storage.get(key)) { return in.readAllBytes(); }
    }

    @Test
    void repairsInPlaceOnceAndIsIdempotent() throws Exception {
        byte[] bad = WebpAnimRepairTest.webp(true, 64, 64, new int[][]{{0, 0, 64, 64, 0}, {0, 0, 64, 64, 0}});
        String key = "stickers/t511-" + UUID.randomUUID() + ".webp";
        storage.put(key, new ByteArrayInputStream(bad), bad.length);
        UUID id = UUID.randomUUID();
        stickers.save(new StickerJpaEntity(id, UUID.randomUUID(), key, "image/webp", bad.length, 64, 64, null, 0,
                Instant.now(), null));

        assertTrue(job.repairAll() >= 1);
        assertArrayEquals(new int[]{2, 2}, WebpAnimRepairTest.flagsOf(read(key)));
        assertEquals(1, stickers.findById(id).orElseThrow().getRev());

        byte[] after = read(key);
        job.repairAll();
        assertArrayEquals(after, read(key));
        assertEquals(1, stickers.findById(id).orElseThrow().getRev());
    }
}
