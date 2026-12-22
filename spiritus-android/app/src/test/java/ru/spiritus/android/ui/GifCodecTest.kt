package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * GIF-кодек редактора (#этап GIF-редактор): LZW round-trip (свой декодер — Android-
 * декодер в unit-тестах недоступен), сборка байтов GIF89a с обратным раскодированием
 * кадров, палитра и карта квантования.
 */
class GifCodecTest {

    private fun roundTrip(pixels: IntArray, minCodeSize: Int) {
        val encoded = gifLzwEncode(pixels, minCodeSize)
        val decoded = gifLzwDecode(encoded, minCodeSize, pixels.size)
        assertArrayEquals(pixels, decoded)
    }

    @Test
    fun lzwRoundTripSimplePattern() {
        roundTrip(IntArray(64) { it % 4 }, 8)
    }

    @Test
    fun lzwRoundTripManyColorsResetsDictionary() {
        // 50k случайных пикселей — словарь (4096) переполняется несколько раз: clear-сбросы.
        val rnd = Random(42)
        roundTrip(IntArray(50_000) { rnd.nextInt(256) }, 8)
    }

    @Test
    fun lzwRoundTripSmallCodeSize() {
        // minCodeSize=2: clear=4, пиксели 0..3 — рост размера кода с 3 бит.
        val rnd = Random(7)
        roundTrip(IntArray(300) { rnd.nextInt(4) }, 2)
    }

    @Test
    fun buildGifBytesRoundTripsFrames() {
        val palette = intArrayOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00)
        val frame0 = IntArray(16) { it % 2 }
        val frame1 = IntArray(16) { (it / 4) % 2 }
        val gif = buildGifBytes(
            4, 4, palette,
            listOf(GifFrameData(frame0, 40), GifFrameData(frame1, 40)),
            hasTransparency = false,
        )
        assertEquals("GIF89a", gif.decodeToString(0, 6))
        assertEquals(0x3B, gif[gif.lastIndex].toInt() and 0xFF)

        // Разбираем структуру: header(6) + LSD(7) + GCT(768) + NETSCAPE(19), затем кадры.
        var offset = 6 + 7 + 768 + 19
        for (expected in listOf(frame0, frame1)) {
            assertEquals(0x21, gif[offset].toInt() and 0xFF)      // extension introducer
            assertEquals(0xF9, gif[offset + 1].toInt() and 0xFF) // Graphic Control Extension
            offset += 8                                          // 0x21 0xF9 0x04 + 4 байта + 0x00
            assertEquals(0x2C, gif[offset].toInt() and 0xFF)      // image descriptor
            offset += 10                                         // 0x2C + left/top/w/h + packed
            val minCodeSize = gif[offset].toInt() and 0xFF
            offset++
            val data = java.io.ByteArrayOutputStream()
            while (true) {
                val len = gif[offset].toInt() and 0xFF
                offset++
                if (len == 0) break
                data.write(gif, offset, len)
                offset += len
            }
            val decoded = gifLzwDecode(data.toByteArray(), minCodeSize, expected.size)
            assertArrayEquals(expected, decoded)
        }
        assertEquals(0x3B, gif[offset].toInt() and 0xFF) // trailer сразу после кадров
    }

    @Test
    fun medianCutKeepsSmallPalettesExact() {
        val colors = intArrayOf(0xFF0000, 0x00FF00, 0x0000FF)
        val hist = IntArray(1 shl 16)
        for (c in colors) hist[argbTo565(c)] = 10
        val palette = medianCutPalette(hist, 255)
        assertEquals(colors.size, palette.size)
        for (c in colors) {
            val expected = key565ToRgb(argbTo565(c))
            assertTrue("нет цвета ${expected.toString(16)}", palette.contains(expected))
        }
    }

    @Test
    fun medianCutLimitsLargePalettes() {
        val rnd = Random(11)
        val hist = IntArray(1 shl 16)
        repeat(20_000) { hist[rnd.nextInt(1 shl 16)] = rnd.nextInt(1, 100) }
        val palette = medianCutPalette(hist, 255)
        assertTrue("размер палитры ${palette.size}", palette.size in 2..255)
    }

    @Test
    fun colorMapMapsExactPaletteColors() {
        val palette = intArrayOf(0xFF0000, 0x00FF00, 0x0000FF)
        val hist = IntArray(1 shl 16)
        for (c in palette) hist[argbTo565(c)] = 5
        val map = buildColorMap(hist, palette)
        for (i in palette.indices) {
            assertEquals(i, map[argbTo565(palette[i])])
        }
    }
}
