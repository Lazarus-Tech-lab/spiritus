package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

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

    @Test
    fun recognizesAnimatedGifAndWebp() {
        // GIF89a
        val gif = fileWith(
            'G'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
            '8'.code.toByte(), '9'.code.toByte(), 'a'.code.toByte(),
            1, 0, 1, 0, 0x80.toByte(), 0, 0
        )
        assertTrue(stickerFileIsAnimated(gif))

        // анимированный WebP: VP8X c флагом ANIM (бит 1 байта флагов на смещении 20)
        val animatedWebp = fileWith(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), 'X'.code.toByte(),
            10, 0, 0, 0, // размер payload VP8X
            0x12,          // флаги: ICC (0x10) + ANIM (0x02)
            0, 0, 0
        )
        assertTrue(stickerFileIsAnimated(animatedWebp))
    }

    @Test
    fun staticWebpAndShortFilesAreNotAnimated() {
        // статичный WebP (чанк VP8 ' ')
        val staticWebp = fileWith(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), ' '.code.toByte(),
        )
        assertFalse(stickerFileIsAnimated(staticWebp))

        // VP8X без ANIM (только ICC)
        val vp8xStatic = fileWith(
            'R'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(),
            0x24, 0, 0, 0,
            'W'.code.toByte(), 'E'.code.toByte(), 'B'.code.toByte(), 'P'.code.toByte(),
            'V'.code.toByte(), 'P'.code.toByte(), '8'.code.toByte(), 'X'.code.toByte(),
            10, 0, 0, 0,
            0x10, 0, 0, 0
        )
        assertFalse(stickerFileIsAnimated(vp8xStatic))

        assertFalse(stickerFileIsAnimated(fileWith('G'.code.toByte(), 'I'.code.toByte())))
        assertFalse(stickerFileIsAnimated(fileWith()))
        assertFalse(stickerFileIsAnimated(File("/nonexistent/sticker")))
    }
}
