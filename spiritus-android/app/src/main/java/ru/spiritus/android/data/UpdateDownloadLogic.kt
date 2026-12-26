package ru.spiritus.android.data

import java.io.IOException

/** Скачанный файл не совпал по размеру с ожидаемым — повтор не поможет. */
class UpdateSizeException(message: String) : IOException(message)

/** Чистая логика докачки APK (без Android) — см. UpdateDownloadLogicTest (#597). */
object UpdateDownloadLogic {
    const val PART_SUFFIX = ".part"

    private val CONTENT_RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""")

    data class ContentRange(val start: Long, val end: Long, val total: Long?)

    /** С какого байта докачивать: размер `.part`. */
    fun resumeFrom(partLen: Long): Long = partLen.coerceAtLeast(0L)

    // Формат: bytes 100-199/200 или с неизвестным итогом (звёздочка вместо числа); звёздочка вместо диапазона и мусор дают null.
    fun parseContentRange(header: String?): ContentRange? {
        val m = CONTENT_RANGE.matchEntire(header?.trim().orEmpty()) ?: return null
        val start = m.groupValues[1].toLongOrNull() ?: return null
        val end = m.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        return ContentRange(start, end, m.groupValues[3].toLongOrNull())
    }

    /** С какого смещения писать ответ: 206 с нужным началом — дописываем, иначе (200 и др.) — с нуля. */
    fun appendOffset(requested: Long, code: Int, contentRange: String?): Long {
        if (requested <= 0 || code != 206) return 0L
        return if (parseContentRange(contentRange)?.start == requested) requested else 0L
    }

    /** Полный размер файла: длина тела + смещение; если неизвестна — размер из релиза. */
    fun expectedTotal(offset: Long, bodyLength: Long, sizeBytes: Long): Long =
        if (bodyLength > 0) offset + bodyLength else sizeBytes

    /** Размер сошёлся с ожидаемым (неизвестный/0 ожидаемый — считаем неполным). */
    fun isComplete(actual: Long, expected: Long): Boolean = expected > 0 && actual == expected

    fun targetName(versionName: String, versionCode: Int) = "spiritus-$versionName-$versionCode.apk"
    fun partName(versionName: String, versionCode: Int) = targetName(versionName, versionCode) + PART_SUFFIX

    /** versionCode из имени `.apk`/`.apk.part`. */
    fun fileVersionCode(name: String): Int? =
        AppUpdater.APK_NAME.matchEntire(name.removeSuffix(PART_SUFFIX))?.groupValues?.get(2)?.toIntOrNull()

    /** Файл уже не нужен: установленная версия не старее. */
    fun isStale(fileVersionCode: Int, installedVersionCode: Int): Boolean = installedVersionCode >= fileVersionCode
}
