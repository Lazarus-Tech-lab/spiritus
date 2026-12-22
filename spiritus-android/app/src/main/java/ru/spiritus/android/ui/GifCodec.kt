package ru.spiritus.android.ui

import ru.spiritus.android.legacy.*
import ru.spiritus.android.legacy.components.*
import ru.spiritus.android.legacy.theme.*

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Movie
import java.io.ByteArrayOutputStream

/**
 * GIF-кодек редактора стикеров (#этап GIF-редактор): обрезка анимации по времени,
 * правки поверх каждого кадра и экспорт в image/gif — формат, который принимает бэкенд.
 *
 * Чистая часть (LZW, палитра, сборка байтов) не зависит от Android — тесты GifCodecTest.
 * Обвязка (Movie, Bitmap) покадрово читает исходный GIF и собирает кадры.
 */

/** Один кадр GIF: индексы палитры (width×height) и задержка в мс. */
internal class GifFrameData(val indices: IntArray, val delayMs: Int)

/** Таймлайн анимации: времена начала кадров (мс) и суммарная длительность. */
internal data class GifTimeline(val timesMs: List<Int>, val durationMs: Int)

/** Индекс прозрачного пикселя: последний слот палитры (палитра строится максимум на 255 цветов). */
private const val TRANSPARENT_INDEX = 255

// ---------------- LZW ----------------

/**
 * Кодировщик LZW для GIF: словарь (префикс, пиксель) → код, рост размера кода по мере
 * заполнения, clear-код при 4096. Словарь переиспользуется между кадрами — наивный
 * `IntArray(1 shl 20)` на каждый кадр давил бы на GC.
 */
internal class GifLzwEncoder {
    private val dict = IntArray(1 shl 20) { -1 } // ключ: (prefix shl 8) or pixel; -1 — пусто (коды ≥ 258)

    fun encode(indices: IntArray, minCodeSize: Int): ByteArray {
        if (indices.isEmpty()) return ByteArray(0)
        val clear = 1 shl minCodeSize
        val eoi = clear + 1
        val out = ByteArrayOutputStream(indices.size + 64)
        var bitBuf = 0
        var bitCnt = 0
        fun writeCode(code: Int, size: Int) {
            bitBuf = bitBuf or (code shl bitCnt)
            bitCnt += size
            while (bitCnt >= 8) {
                out.write(bitBuf and 0xFF)
                bitBuf = bitBuf ushr 8
                bitCnt -= 8
            }
        }

        var codeSize = minCodeSize + 1
        var next = eoi + 1
        writeCode(clear, codeSize)
        var prefix = indices[0]
        for (i in 1 until indices.size) {
            val pixel = indices[i]
            val key = (prefix shl 8) or pixel
            val found = dict[key]
            if (found >= 0) {
                prefix = found
                continue
            }
            writeCode(prefix, codeSize)
            if (next < 4096) {
                dict[key] = next
                next++
                // Декодер увеличит размер кода на шаг позже (entry создаётся при чтении
                // следующего кода) — опережаем на единицу: (1 << codeSize) + 1.
                if (next == (1 shl codeSize) + 1 && codeSize < 12) codeSize++
            } else {
                writeCode(clear, codeSize)
                dict.fill(-1)
                next = eoi + 1
                codeSize = minCodeSize + 1
            }
            prefix = pixel
        }
        writeCode(prefix, codeSize)
        writeCode(eoi, codeSize)
        if (bitCnt > 0) out.write(bitBuf and 0xFF)
        dict.fill(-1)
        return out.toByteArray()
    }
}

/** Обёртка для тестов: свежий кодировщик на один вызов. */
internal fun gifLzwEncode(indices: IntArray, minCodeSize: Int): ByteArray =
    GifLzwEncoder().encode(indices, minCodeSize)

/**
 * Декодер LZW (нужен тестам: сверять закодированный поток с исходными пикселями —
 * Android-декодер в unit-тестах недоступен). Таблица: prefix (префикс) + первый пиксель
 * (для KwKwK) + последний пиксель (для развёртки: entry = bytes(prefix) + [last]).
 */
internal fun gifLzwDecode(data: ByteArray, minCodeSize: Int, pixelCount: Int): IntArray {
    val clear = 1 shl minCodeSize
    val eoi = clear + 1
    var codeSize = minCodeSize + 1
    var next = eoi + 1
    val prefixArr = IntArray(4096)
    val firstArr = IntArray(4096)
    val lastArr = IntArray(4096)
    val chain = IntArray(4096)
    var bitPos = 0
    var outPos = 0
    val out = IntArray(pixelCount)
    var oldCode = -1
    var prevFirst = -1 // первый пиксель строки oldCode

    fun readCode(): Int {
        var value = 0
        for (i in 0 until codeSize) {
            if (bitPos shr 3 >= data.size) return eoi
            val byte = data[bitPos shr 3].toInt() and 0xFF
            value = value or (((byte shr (bitPos and 7)) and 1) shl i)
            bitPos++
        }
        return value
    }

    // Разворачивает entry в out: пиксель-терминал, затем последние пиксели цепочки.
    fun expandInto(code: Int): Int {
        var pos = 0
        var c = code
        var guard = 0
        while (c >= clear + 2 && guard++ < 4096) {
            chain[pos++] = c
            c = prefixArr[c]
        }
        val firstPixel = if (c in 0 until clear) c else 0
        if (outPos < out.size) out[outPos++] = firstPixel
        while (pos > 0 && outPos < out.size) {
            out[outPos++] = lastArr[chain[--pos]]
        }
        return firstPixel
    }

    while (outPos < pixelCount) {
        val code = readCode()
        when {
            code == clear -> {
                codeSize = minCodeSize + 1
                next = eoi + 1
                oldCode = -1
                prevFirst = -1
            }
            code == eoi -> break
            code < clear -> {
                // одиночный пиксель
                if (outPos < out.size) out[outPos++] = code
                if (oldCode >= 0 && next < 4096) {
                    prefixArr[next] = oldCode
                    firstArr[next] = prevFirst
                    lastArr[next] = code
                    next++
                    if (next == (1 shl codeSize) && codeSize < 12) codeSize++
                }
                prevFirst = code
                oldCode = code
            }
            code < next -> {
                // код из таблицы
                val first = expandInto(code)
                if (oldCode >= 0 && next < 4096) {
                    prefixArr[next] = oldCode
                    firstArr[next] = prevFirst
                    lastArr[next] = first
                    next++
                    if (next == (1 shl codeSize) && codeSize < 12) codeSize++
                }
                prevFirst = first
                oldCode = code
            }
            else -> {
                // KwKwK: код равен следующему свободному — расширяем строку oldCode
                if (oldCode < 0) break
                val first = expandInto(oldCode)
                if (outPos < out.size) out[outPos++] = first
                if (next < 4096) {
                    prefixArr[next] = oldCode
                    firstArr[next] = prevFirst
                    lastArr[next] = first
                    next++
                    if (next == (1 shl codeSize) && codeSize < 12) codeSize++
                }
                prevFirst = first
                oldCode = code
            }
        }
    }
    return out
}

// ---------------- Палитра ----------------

/** 16-битный ключ RGB (5-6-5) для гистограммы и карты квантования. */
internal fun argbTo565(argb: Int): Int {
    val r = ((argb ushr 16) and 0xFF) shr 3
    val g = ((argb ushr 8) and 0xFF) shr 2
    val b = (argb and 0xFF) shr 3
    // Скобки обязательны: infix-операции в Kotlin имеют одинаковый приоритет.
    return (r shl 11) or (g shl 5) or b
}

/** Ключ 565 → полный RGB (биты разворачиваются: 5 → 8). */
internal fun key565ToRgb(key: Int): Int {
    val r = (key shr 11) and 0x1F
    val g = (key shr 5) and 0x3F
    val b = key and 0x1F
    val r8 = (r shl 3) or (r shr 2)
    val g8 = (g shl 2) or (g shr 4)
    val b8 = (b shl 3) or (b shr 2)
    return (r8 shl 16) or (g8 shl 8) or b8
}

/**
 * Mean-cut палитра по гистограмме 565-ключей: коробки делим по каналу с наибольшим
 * размахом, порог — «частотная медиана» (32 бина канала, кумулятивная половина),
 * цвет коробки — взвешенное среднее. Сортировок нет — только partition, поэтому
 * дешевле медианного cut'а и достаточно точен для стикеров.
 */
internal fun medianCutPalette(hist: IntArray, maxColors: Int): IntArray {
    val keys = ArrayList<Int>(256)
    val freqs = ArrayList<Int>(256)
    for (key in hist.indices) {
        if (hist[key] > 0) {
            keys.add(key)
            freqs.add(hist[key])
        }
    }
    if (keys.isEmpty()) return intArrayOf(0x000000)
    if (keys.size <= maxColors) {
        return IntArray(keys.size) { i -> key565ToRgb(keys[i]) }
    }

    // Коробка — диапазон [from, until) в параллельных списках keys/freqs.
    var boxCount = 1
    val from = IntArray(maxColors * 2)
    val until = IntArray(maxColors * 2)
    from[0] = 0
    until[0] = keys.size

    fun boxStats(f: Int, u: Int): Long {
        // объём (размах по каналам) в старших битах + частота в младших
        var minR = 31; var maxR = 0
        var minG = 63; var maxG = 0
        var minB = 31; var maxB = 0
        var total = 0L
        for (i in f until u) {
            val k = keys[i]
            val r = (k shr 11) and 0x1F
            val g = (k shr 5) and 0x3F
            val b = k and 0x1F
            if (r < minR) minR = r
            if (r > maxR) maxR = r
            if (g < minG) minG = g
            if (g > maxG) maxG = g
            if (b < minB) minB = b
            if (b > maxB) maxB = b
            total += freqs[i]
        }
        val volume = (maxR - minR + 1) * (maxG - minG + 1) * (maxB - minB + 1)
        return volume.toLong() shl 24 or (total.coerceAtMost((1L shl 24) - 1))
    }

    while (boxCount < maxColors) {
        // ищем делимую коробку с максимальным объёмом
        var best = -1
        var bestScore = -1L
        for (b in 0 until boxCount) {
            if (until[b] - from[b] < 2) continue
            val score = boxStats(from[b], until[b])
            if (score > bestScore) {
                bestScore = score
                best = b
            }
        }
        if (best < 0) break
        val f = from[best]
        val u = until[best]

        // канал с наибольшим размахом
        var minR = 31; var maxR = 0
        var minG = 63; var maxG = 0
        var minB = 31; var maxB = 0
        for (i in f until u) {
            val k = keys[i]
            val r = (k shr 11) and 0x1F
            val g = (k shr 5) and 0x3F
            val b = k and 0x1F
            if (r < minR) minR = r
            if (r > maxR) maxR = r
            if (g < minG) minG = g
            if (g > maxG) maxG = g
            if (b < minB) minB = b
            if (b > maxB) maxB = b
        }
        val rangeR = maxR - minR
        val rangeG = maxG - minG
        val rangeB = maxB - minB
        val channel = when {
            rangeG >= rangeR && rangeG >= rangeB -> 1
            rangeR >= rangeB -> 0
            else -> 2
        }

        // «частотная медиана»: 32 бина канала, кумулятивная половина частоты
        val bins = IntArray(32)
        for (i in f until u) {
            val k = keys[i]
            val bin = when (channel) {
                0 -> (k shr 11) and 0x1F
                1 -> (k shr 5) and 0x3F
                else -> k and 0x1F
            } shr if (channel == 1) 1 else 0 // 63 → 31 бина
            bins[bin] += freqs[i]
        }
        var half = 0
        for (bin in bins) half += bin
        half /= 2
        var threshold = 0
        var acc = 0
        for (bin in bins.indices) {
            acc += bins[bin]
            if (acc >= half) {
                threshold = bin
                break
            }
        }
        // Бины: R/B — 32 значения (1:1), G — 32 бина по два значения (value shr 1).
        val cutValue = if (channel == 1) threshold shl 1 else threshold
        fun channelOf(key: Int): Int = when (channel) {
            0 -> (key shr 11) and 0x1F
            1 -> (key shr 5) and 0x3F
            else -> key and 0x1F
        }

        // partition по порогу
        var left = f
        var right = u - 1
        while (left <= right) {
            if (channelOf(keys[left]) < cutValue) left++
            else {
                val tk = keys[left]; keys[left] = keys[right]; keys[right] = tk
                val tf = freqs[left]; freqs[left] = freqs[right]; freqs[right] = tf
                right--
            }
        }
        val mid = left
        if (mid <= f || mid >= u) {
            // не удалось разделить — помечаем коробку конченной
            from[best] = f
            until[best] = f + 1
            continue
        }
        // сдвигаем: коробка best → [f, mid), новая коробка → [mid, u)
        if (boxCount < maxColors) {
            from[best] = f
            until[best] = mid
            from[boxCount] = mid
            until[boxCount] = u
            boxCount++
        }
    }
    // цвета коробок — взвешенные средние
    val palette = IntArray(boxCount)
    for (b in 0 until boxCount) {
        var sumR = 0L; var sumG = 0L; var sumB = 0L; var total = 0L
        for (i in from[b] until until[b]) {
            val k = keys[i]
            val w = freqs[i].toLong()
            sumR += ((k shr 11) and 0x1F) * w
            sumG += ((k shr 5) and 0x3F) * w
            sumB += (k and 0x1F) * w
            total += w
        }
        if (total == 0L) total = 1L
        val r = (sumR / total).toInt().coerceIn(0, 31)
        val g = (sumG / total).toInt().coerceIn(0, 63)
        val b8 = (sumB / total).toInt().coerceIn(0, 31)
        val r8 = (r shl 3) or (r shr 2)
        val g8 = (g shl 2) or (g shr 4)
        val bRgb = (b8 shl 3) or (b8 shr 2)
        palette[b] = (r8 shl 16) or (g8 shl 8) or bRgb
    }
    return palette
}

/** Карта 16-битного ключа 565 → индекс палитры (ближайший цвет); для ключей вне гистограммы — линейный поиск. */
internal fun buildColorMap(hist: IntArray, palette: IntArray): IntArray {
    val map = IntArray(1 shl 16) { -1 }
    for (key in hist.indices) {
        if (hist[key] <= 0) continue
        val rgb = key565ToRgb(key)
        var best = 0
        var bestDist = Int.MAX_VALUE
        for (i in palette.indices) {
            val p = palette[i]
            val dr = ((rgb ushr 16) and 0xFF) - ((p ushr 16) and 0xFF)
            val dg = ((rgb ushr 8) and 0xFF) - ((p ushr 8) and 0xFF)
            val db = (rgb and 0xFF) - (p and 0xFF)
            val dist = dr * dr + dg * dg + db * db
            if (dist < bestDist) {
                bestDist = dist
                best = i
            }
        }
        map[key] = best
    }
    return map
}

// ---------------- Сборка GIF ----------------

/**
 * Собирает байты GIF89a: палитра дополняется до 256 (последний слот — прозрачность),
 * кадры идут с GCE (disposal=2, задержка в 1/100 с), бесконечный цикл NETSCAPE.
 */
internal fun buildGifBytes(
    width: Int,
    height: Int,
    palette: IntArray,
    frames: List<GifFrameData>,
    hasTransparency: Boolean,
): ByteArray {
    require(frames.isNotEmpty()) { "GIF without frames" }
    val out = ByteArrayOutputStream()
    out.write("GIF89a".toByteArray(Charsets.US_ASCII))
    fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v shr 8) and 0xFF)
    }
    writeShort(width)
    writeShort(height)
    out.write(0xF7) // GCT present, color resolution 7, размер палитры 256
    out.write(0)    // background color index
    out.write(0)    // pixel aspect ratio

    // Global Color Table (256×3)
    for (i in 0 until 256) {
        val rgb = if (i < palette.size) palette[i] else 0
        out.write((rgb ushr 16) and 0xFF)
        out.write((rgb ushr 8) and 0xFF)
        out.write(rgb and 0xFF)
    }

    // NETSCAPE2.0 — бесконечный цикл
    out.write(byteArrayOf(
        0x21, 0xFF.toByte(), 0x0B,
        'N'.code.toByte(), 'E'.code.toByte(), 'T'.code.toByte(), 'S'.code.toByte(),
        'C'.code.toByte(), 'A'.code.toByte(), 'P'.code.toByte(), 'E'.code.toByte(),
        '2'.code.toByte(), '.'.code.toByte(), '0'.code.toByte(),
        0x03, 0x01, 0x00, 0x00, 0x00,
    ))

    val encoder = GifLzwEncoder()
    for (frame in frames) {
        // Graphic Control Extension
        val delay = (frame.delayMs / 10).coerceIn(1, 65535)
        out.write(0x21)
        out.write(0xF9)
        out.write(0x04)
        out.write((if (hasTransparency) 0x08 else 0x00) or 0x04) // disposal=2 + флаг прозрачности
        out.write(delay and 0xFF)
        out.write((delay shr 8) and 0xFF)
        out.write(if (hasTransparency) TRANSPARENT_INDEX else 0)
        out.write(0x00)

        // Image Descriptor (без Local Color Table)
        out.write(0x2C)
        writeShort(0)
        writeShort(0)
        writeShort(width)
        writeShort(height)
        out.write(0x00)

        val data = encoder.encode(frame.indices, 8)
        out.write(8) // LZW min code size
        var pos = 0
        while (pos < data.size) {
            val len = minOf(255, data.size - pos)
            out.write(len)
            out.write(data, pos, len)
            pos += len
        }
        out.write(0x00) // конец подблоков
    }
    out.write(0x3B) // trailer
    return out.toByteArray()
}

// ---------------- Обвязка Android (Movie/Bitmap) ----------------

/**
 * Сканирует анимацию: перебирает кадры по сетке [FRAME_STEP_MS] и запоминает времена
 * начала уникальных кадров (дедуп по FNV-хэшу пикселей — GIF часто хранит кадры
 * с задержками мельче сетки). Если кадр один или Movie не понял формат — null.
 */
internal fun scanGifTimeline(bytes: ByteArray, maxDurationMs: Int = 6000): GifTimeline? {
    return try {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val w = movie.width()
        val h = movie.height()
        val duration = movie.duration()
        if (w <= 0 || h <= 0 || duration <= 0) return null
        val limit = minOf(duration, maxDurationMs)
        val probe = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(probe)
        val pixels = IntArray(w * h)
        val times = mutableListOf<Int>()
        var lastHash = Long.MIN_VALUE
        var t = 0
        while (t <= limit) {
            movie.setTime(t)
            probe.eraseColor(0)
            movie.draw(canvas, 0f, 0f)
            probe.getPixels(pixels, 0, w, 0, 0, w, h)
            var hash = -0x340d631b75dc43e6L // FNV offset basis
            for (p in pixels) {
                hash = (hash xor p.toLong()) * 0x100000001b3L
            }
            if (hash != lastHash) {
                times.add(t)
                lastHash = hash
            }
            t += FRAME_STEP_MS
        }
        probe.recycle()
        if (times.size <= 1) null else GifTimeline(times, limit)
    } catch (e: Exception) {
        null
    }
}

private const val FRAME_STEP_MS = 20

/** Рисует кадр анимации в момент [timeMs] (для превью в редакторе). */
internal fun renderGifFrame(bytes: ByteArray, timeMs: Int): Bitmap? {
    return try {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val w = movie.width()
        val h = movie.height()
        if (w <= 0 || h <= 0) return null
        movie.setTime(timeMs)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0)
        movie.draw(Canvas(bitmap), 0f, 0f)
        bitmap
    } catch (e: Exception) {
        null
    }
}

/**
 * Экспорт анимации в GIF (#этап GIF-редактор): кадры прогоняются через штатный
 * [exportSticker] с кропом (зум/пан — как для статичной картинки; правки к анимации
 * не применяются), затем квантируются в общую палитру (гистограмма по всем кадрам
 * экспорта) и кодируются LZW. Кадры рисуются поштучно и не хранятся —
 * 512×512 × N не помещается в память.
 */
internal fun exportStickerGif(
    bytes: ByteArray,
    times: List<Int>,
    zoom: Float,
    panX: Float,
    panY: Float,
    outSize: Int = 512,
): ByteArray? {
    return try {
        val movie = Movie.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val w = movie.width()
        val h = movie.height()
        if (w <= 0 || h <= 0 || times.isEmpty()) return null
        val selected = times

        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        val pixels = IntArray(outSize * outSize)

        // Шаг 1 — гистограмма цветов экспортированных кадров (кроп меняет пиксели).
        val hist = IntArray(1 shl 16)
        for (t in selected) {
            movie.setTime(t)
            source.eraseColor(0)
            movie.draw(canvas, 0f, 0f)
            val frame = exportSticker(source, zoom, panX, panY, StickerContent(), outSize)
            frame.getPixels(pixels, 0, outSize, 0, 0, outSize, outSize)
            for (i in pixels.indices) {
                if ((pixels[i] ushr 24) >= 128) hist[argbTo565(pixels[i])]++
            }
            frame.recycle()
        }

        // Шаг 2 — палитра и карта квантования.
        val palette = medianCutPalette(hist, TRANSPARENT_INDEX)
        val colorMap = buildColorMap(hist, palette)

        // Шаг 3 — кадры: квантование + LZW, задержки по сетке сканирования.
        val frames = ArrayList<GifFrameData>(selected.size)
        var hasTransparency = false
        val indices = IntArray(outSize * outSize)
        for (i in selected.indices) {
            val t = selected[i]
            movie.setTime(t)
            source.eraseColor(0)
            movie.draw(canvas, 0f, 0f)
            val frame = exportSticker(source, zoom, panX, panY, StickerContent(), outSize)
            frame.getPixels(pixels, 0, outSize, 0, 0, outSize, outSize)
            for (j in pixels.indices) {
                val p = pixels[j]
                if ((p ushr 24) < 128) {
                    indices[j] = TRANSPARENT_INDEX
                    hasTransparency = true
                } else {
                    val key = argbTo565(p)
                    val mapped = colorMap[key]
                    indices[j] = if (mapped >= 0) mapped else nearestPaletteIndex(key565ToRgb(key), palette)
                }
            }
            frame.recycle()
            // Задержка по сетке сканирования; последний кадр — как предыдущий (или 100 мс).
            val delayMs = when {
                i + 1 < selected.size -> selected[i + 1] - t
                i > 0 -> selected[i] - selected[i - 1]
                else -> 100
            }
            frames.add(GifFrameData(indices.copyOf(), delayMs.coerceIn(10, 6000)))
        }
        source.recycle()
        buildGifBytes(outSize, outSize, palette, frames, hasTransparency)
    } catch (e: Exception) {
        null
    }
}

private fun nearestPaletteIndex(rgb: Int, palette: IntArray): Int {
    var best = 0
    var bestDist = Int.MAX_VALUE
    for (i in palette.indices) {
        val p = palette[i]
        val dr = ((rgb ushr 16) and 0xFF) - ((p ushr 16) and 0xFF)
        val dg = ((rgb ushr 8) and 0xFF) - ((p ushr 8) and 0xFF)
        val db = (rgb and 0xFF) - (p and 0xFF)
        val dist = dr * dr + dg * dg + db * db
        if (dist < bestDist) {
            bestDist = dist
            best = i
        }
    }
    return best
}
