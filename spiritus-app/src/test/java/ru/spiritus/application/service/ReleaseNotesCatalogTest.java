package ru.spiritus.application.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** #697: каталог заметок «Что нового». */
class ReleaseNotesCatalogTest {
    @Test
    void readsBundledNotes() {
        ReleaseNotesCatalog c = new ReleaseNotesCatalog();
        assertFalse(c.versions().isEmpty(), "в ресурсах есть хотя бы один файл заметок");
        for (String v : c.versions()) {
            assertTrue(ReleaseNotesCatalog.VERSION.matcher(v).matches(), v);
            long items = c.text(v).orElseThrow().lines().filter(l -> !l.isBlank()).count();
            assertTrue(items >= 3 && items <= 7, v + ": пунктов " + items);
        }
        assertTrue(c.text("1.38.77").isPresent());
    }

    @Test
    void comparesNumerically() {
        assertTrue(ReleaseNotesCatalog.compare("1.9", "1.10") < 0);
        assertTrue(ReleaseNotesCatalog.compare("1.38.100", "1.38.99") > 0);
        assertEquals(0, ReleaseNotesCatalog.compare("1.2", "1.2.0"));
        ReleaseNotesCatalog c = new ReleaseNotesCatalog(Map.of("1.10", "b", "1.9", "a", "1.2", "c"));
        assertEquals(List.of("1.2", "1.9", "1.10"), c.versions());
        assertEquals("1.10", c.latest().orElseThrow());
    }
}
