package ru.spiritus.android.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Фикс прозрачности стикеров: новый стикер — WebP-картинка (RIFF....WEBP), старый — WebM.
 * Формат файла определяется по сигнатуре, а не по contentType/расширению.
 */
class StickerFileTest {

    private fun fileWith(vararg bytes: Byte): File =
        File.createTempFile("sticker-test", null).apply {
            deleteOnExit()
            writeBytes(ByteArray(bytes.size) { bytes[it] })
        }

    @Test
    fun recognizesWebpBySignature() {
        val webp = byteArrayOf(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte(),
        )
        assertTrue(stickerFileIsImage(fileWith(*webp)))
    }

    @Test
    fun recognizesWebmAsVideo() {
        // EBML-заголовок WebM: 1A 45 DF A3
        val webm = byteArrayOf(0x1A.toByte(), 0x45.toByte(), 0xDF.toByte(), 0xA3.toByte(), 0x42, 0x86.toByte(), 0x81.toByte(), 0x01)
        assertFalse(stickerFileIsImage(fileWith(*webm)))
    }

    @Test
    fun shortOrGarbageFileIsNotImage() {
        assertFalse(stickerFileIsImage(fileWith('R'.code.toByte(), 'I'.code.toByte())))
        assertFalse(stickerFileIsImage(fileWith()))
        assertFalse(stickerFileIsImage(File("/nonexistent/sticker")))
    }
}
