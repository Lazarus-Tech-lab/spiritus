package ru.spiritus.android.core

import java.security.MessageDigest

/**
 * #168: картинка, вставленная клавиатурой (commitContent), похожа на стикер?
 * Стикер — WebP или PNG с альфа-каналом, не больше [MAX_SIDE] по стороне и [MAX_BYTES] по размеру.
 * GIF и обычные фото (JPEG, большие PNG-скриншоты) — не стикеры, идут прежним путём (превью медиа).
 */
object KeyboardStickers {
    const val MAX_SIDE = 1024
    const val MAX_BYTES = 1_000_000

    data class ImageInfo(val format: String, val width: Int, val height: Int, val alpha: Boolean)

    fun looksLikeSticker(bytes: ByteArray): Boolean {
        if (bytes.size > MAX_BYTES) return false
        val info = probe(bytes) ?: return false
        if (info.width <= 0 || info.height <= 0) return false
        if (maxOf(info.width, info.height) > MAX_SIDE) return false
        return info.format == "webp" || (info.format == "png" && info.alpha)
    }

    /** Формат и размер по заголовку файла (без декодирования). */
    fun probe(b: ByteArray): ImageInfo? {
        if (b.size >= 26 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte()) {
            val colorType = b[25].toInt() and 0xFF
            return ImageInfo("png", u32be(b, 16), u32be(b, 20), colorType == 4 || colorType == 6)
        }
        if (b.size >= 30 && ascii(b, 0, 4) == "RIFF" && ascii(b, 8, 4) == "WEBP") {
            return when (ascii(b, 12, 4)) {
                "VP8X" -> ImageInfo("webp", 1 + u24le(b, 24), 1 + u24le(b, 27), (b[20].toInt() and 0x10) != 0)
                "VP8L" -> {
                    val bits = u32le(b, 21)
                    ImageInfo("webp", (bits and 0x3FFF) + 1, ((bits ushr 14) and 0x3FFF) + 1, true)
                }
                "VP8 " -> ImageInfo("webp", u16le(b, 26) and 0x3FFF, u16le(b, 28) and 0x3FFF, false)
                else -> null
            }
        }
        return null
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun ascii(b: ByteArray, off: Int, len: Int) = String(b, off, len, Charsets.US_ASCII)
    private fun u16le(b: ByteArray, o: Int) = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)
    private fun u24le(b: ByteArray, o: Int) = u16le(b, o) or ((b[o + 2].toInt() and 0xFF) shl 16)
    private fun u32le(b: ByteArray, o: Int) = u24le(b, o) or ((b[o + 3].toInt() and 0xFF) shl 24)
    private fun u32be(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
}
