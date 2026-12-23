package ru.spiritus.web.controller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Разбор одиночного Range (RFC 7233) для паузы/дозагрузки на клиенте. */
class AttachmentControllerRangeTest {

    @Test
    void noOrUnsupportedHeaderMeansFullResponse() {
        assertNull(AttachmentController.parseRange(null, 10));
        assertNull(AttachmentController.parseRange("", 10));
        assertNull(AttachmentController.parseRange("chars=0-5", 10));
        assertNull(AttachmentController.parseRange("bytes=abc", 10));
        assertNull(AttachmentController.parseRange("bytes=5-1", 10));
        assertNull(AttachmentController.parseRange("bytes=0-1,4-5", 10)); // мульти-Range не поддерживаем
    }

    @Test
    void singleRangesParseAndClampToTotal() {
        assertArrayEquals(new long[]{0, 9}, AttachmentController.parseRange("bytes=0-9", 10));
        assertArrayEquals(new long[]{2, 9}, AttachmentController.parseRange("bytes=2-", 10));
        assertArrayEquals(new long[]{2, 5}, AttachmentController.parseRange("bytes=2-5", 10));
        assertArrayEquals(new long[]{2, 9}, AttachmentController.parseRange("bytes=2-99", 10)); // конец за пределами
        assertArrayEquals(new long[]{7, 9}, AttachmentController.parseRange("bytes=-3", 10)); // суффикс
        assertArrayEquals(new long[]{0, 9}, AttachmentController.parseRange("bytes=-99", 10)); // суффикс больше файла
    }

    @Test
    void unsatisfiableRangesReject() {
        assertThrows(IllegalArgumentException.class, () -> AttachmentController.parseRange("bytes=99-", 10));
        assertThrows(IllegalArgumentException.class, () -> AttachmentController.parseRange("bytes=-0", 10));
        assertThrows(IllegalArgumentException.class, () -> AttachmentController.parseRange("bytes=0-", 0));
    }

    /** #313: If-None-Match — список, «*», слабые ETag; ETag различает вариант и размер. */
    @Test
    void etagMatching() {
        java.util.UUID id = java.util.UUID.randomUUID();
        String e = AttachmentController.contentEtag(id, null, 10);
        org.junit.jupiter.api.Assertions.assertNotEquals(e, AttachmentController.contentEtag(id, "thumb", 10));
        org.junit.jupiter.api.Assertions.assertNotEquals(e, AttachmentController.contentEtag(id, null, 11));
        org.junit.jupiter.api.Assertions.assertTrue(AttachmentController.etagMatches(e, e));
        org.junit.jupiter.api.Assertions.assertTrue(AttachmentController.etagMatches("\"x\", W/" + e, e));
        org.junit.jupiter.api.Assertions.assertTrue(AttachmentController.etagMatches("*", e));
        org.junit.jupiter.api.Assertions.assertFalse(AttachmentController.etagMatches(null, e));
        org.junit.jupiter.api.Assertions.assertFalse(AttachmentController.etagMatches("\"x\"", e));
    }
}
