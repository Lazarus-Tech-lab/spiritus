package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.Drawable
import android.os.Build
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

/**
 * Анимированный файл: GIF87a/GIF89a либо анимированный WebP — расширенный формат VP8X
 * c флагом Animation (бит 1 байта флагов, payload VP8X начинается со смещения 20 от начала).
 * Бэкенд GIF конвертирует в анимированный WebP, поэтому на клиенте в основном VP8X.
 */
internal fun stickerFileIsAnimated(file: File): Boolean = try {
    file.inputStream().use { input ->
        val header = ByteArray(21)
        var read = 0
        while (read < header.size) {
            val n = input.read(header, read, header.size - read)
            if (n < 0) break
            read += n
        }
        val gif = read >= 6 &&
            header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() && (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        val webp = read >= 21 &&
            header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte() &&
            header[12] == 'V'.code.toByte() && header[13] == 'P'.code.toByte() &&
            header[14] == '8'.code.toByte() && header[15] == 'X'.code.toByte() &&
            (header[20].toInt() and 0x02) != 0
        gif || webp
    }
} catch (e: Exception) {
    false
}

/**
 * Декодирует анимированный стикер через ImageDecoder (API 28+): GIF и анимированный WebP
 * дают AnimatedImageDrawable с бесконечным циклом. На API < 28 анимированный WebP/GIF
 * не декодируется — возвращаем null, вызывающий показывает статичный кадр или скелетон.
 */
internal fun decodeAnimatedSticker(file: File): Drawable? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
    return runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file))
    }.getOrNull()
}
