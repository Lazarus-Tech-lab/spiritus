package ru.spiritus.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AppLogTest {
    @Test fun sanitizeRemovesSecrets() {
        val s = AppLog.sanitize("Authorization: Bearer abc.def-123 url?token=XYZ&x=1 mail a.b@c.ru key " + "A".repeat(50))
        assertFalse(s.contains("abc.def-123"))
        assertFalse(s.contains("XYZ"))
        assertFalse(s.contains("a.b@c.ru"))
        assertFalse(s.contains("A".repeat(50)))
        assertTrue(s.contains("x=1"))
    }

    @Test fun plainTextUntouched() = assertEquals("sse connected", AppLog.sanitize("sse connected"))

    @Test fun writerRotates() {
        val dir = Files.createTempDirectory("logs").toFile()
        val w = LogFileWriter(dir, maxBytes = 100)
        repeat(10) { w.append("line-$it-" + "x".repeat(20)) }
        assertTrue(w.previous.exists())
        assertTrue(w.current.length() <= 100)
        val all = w.readAll()
        assertTrue(all.contains("line-9"))
        assertFalse(all.contains("line-0"))
        dir.deleteRecursively()
    }
}
