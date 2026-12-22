package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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

/**
 * Столбики волны. [progress] 0..1 — доля, закрашенная [activeColor] (проигрывание/обрезка).
 * Если [alignEnd], показываются последние столбики (живая запись бежит справа налево).
 */
@Composable
fun WaveformBars(
    levels: List<Float>,
    modifier: Modifier = Modifier,
    progress: Float = 0f,
    activeColor: Color,
    inactiveColor: Color,
    barWidth: Dp = 3.dp,
    gap: Dp = 2.dp,
    alignEnd: Boolean = false
) {
    Canvas(modifier) {
        val bw = barWidth.toPx()
        val step = bw + gap.toPx()
        val count = max(1, ((size.width + gap.toPx()) / step).toInt())
        val bars = if (alignEnd) {
            val tail = levels.takeLast(count)
            List(count - tail.size) { 0f } + tail
        } else {
            val r = WaveformCodec.resample(levels, count)
            // Короткую запись растягиваем на всю ширину.
            if (r.isEmpty()) List(count) { 0f }
            else List(count) { i -> r[(i * r.size / count).coerceIn(0, r.lastIndex)] }
        }
        val minH = 2.dp.toPx()
        val radius = CornerRadius(bw / 2, bw / 2)
        bars.forEachIndexed { i, level ->
            val h = max(minH, level.coerceIn(0f, 1f) * size.height)
            val x = i * step
            val active = (i + 0.5f) / count <= progress
            drawRoundRect(
                color = if (active) activeColor else inactiveColor,
                topLeft = Offset(x, (size.height - h) / 2),
                size = Size(bw, h),
                cornerRadius = radius
            )
        }
    }
}

/** Пульсирующая красная точка — «идёт запись». */
@Composable
fun RecordingDot(color: Color, size: Dp = 10.dp) {
    val transition = rememberInfiniteTransition(label = "rec-dot")
    val alpha by transition.animateFloat(
        initialValue = 1f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "rec-dot-alpha"
    )
    Box(Modifier.size(size).alpha(alpha).clip(CircleShape).background(color))
}
