package ru.spiritus.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/**
 * Стикер в кэше — картинка WebP с прозрачностью (новые, фикс прозрачного фона) либо старый
 * WebM-ролик (плеер Android не показывает альфу VP9 — фон был чёрным). Что в файле, решаем
 * по сигнатуре RIFF....WEBP, а не по contentType/расширению: один и тот же файл скачивается
 * и из чата, и из паков, где тип известен не всегда.
 */
internal fun stickerFileIsImage(file: File): Boolean = try {
    file.inputStream().use { input ->
        val header = ByteArray(12)
        var read = 0
        while (read < header.size) {
            val n = input.read(header, read, header.size - read)
            if (n < 0) break
            read += n
        }
        read == header.size &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte()
    }
} catch (e: Exception) {
    false
}

/** Декодирует стикер-картинку с ограничением стороны: стикер 512×512, но API может прислать крупнее. */
internal fun decodeStickerBitmap(file: File): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    val max = maxOf(bounds.outWidth, bounds.outHeight)
    if (max <= 0) {
        null
    } else {
        var sample = 1
        while (max / sample > 1024) sample *= 2
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }
} catch (e: Exception) {
    null
}
