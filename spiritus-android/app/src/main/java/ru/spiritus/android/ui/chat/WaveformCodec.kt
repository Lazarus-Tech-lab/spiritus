package ru.spiritus.android.ui.chat

import java.util.Base64
import kotlin.math.log10
import kotlin.math.max

/**
 * Форма волны голосового (как в Telegram): уровни 0..1, на сервер уходят
 * base64 от ≤100 байт (0..255) — поле `waveform` вложения (бэкенд 1.2.0).
 */
object WaveformCodec {
    const val MAX_POINTS = 100

    /** MediaRecorder.maxAmplitude (0..32767) → 0..1 по логарифмической шкале (−50 дБ..0 дБ). */
    fun normalizeAmplitude(maxAmplitude: Int): Float {
        if (maxAmplitude <= 0) return 0f
        val db = 20.0 * log10(maxAmplitude / 32767.0)
        return ((db + 50.0) / 50.0).toFloat().coerceIn(0f, 1f)
    }

    /** Сжимает ряд до [points] столбиков, беря максимум в каждом отрезке (пики не теряются). */
    fun resample(levels: List<Float>, points: Int): List<Float> {
        if (levels.isEmpty() || points <= 0) return emptyList()
        if (levels.size <= points) return levels
        return List(points) { i ->
            val from = i * levels.size / points
            val to = max(from + 1, (i + 1) * levels.size / points)
            var m = 0f
            for (j in from until to) if (levels[j] > m) m = levels[j]
            m
        }
    }

    /** Часть записи между долями [startFrac]..[endFrac] (для обрезки перед отправкой). */
    fun slice(levels: List<Float>, startFrac: Float, endFrac: Float): List<Float> {
        if (levels.isEmpty()) return levels
        val from = (startFrac.coerceIn(0f, 1f) * levels.size).toInt().coerceIn(0, levels.size - 1)
        val to = (endFrac.coerceIn(0f, 1f) * levels.size).toInt().coerceIn(from + 1, levels.size)
        return levels.subList(from, to)
    }

    fun encode(levels: List<Float>): String? {
        val points = resample(levels, MAX_POINTS)
        if (points.isEmpty()) return null
        val bytes = ByteArray(points.size) { (points[it].coerceIn(0f, 1f) * 255f).toInt().toByte() }
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun decode(waveform: String?): List<Float>? {
        if (waveform.isNullOrBlank()) return null
        val bytes = runCatching { Base64.getDecoder().decode(waveform.trim()) }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return bytes.map { (it.toInt() and 0xFF) / 255f }
    }

    /** Псевдо-волна для старых голосовых без `waveform`: стабильная по id. */
    fun placeholder(seed: String, points: Int = 32): List<Float> {
        var h = seed.hashCode()
        return List(points) {
            h = h * 1103515245 + 12345
            0.25f + ((h ushr 16) and 0x7FFF) / 32767f * 0.6f
        }
    }
}
