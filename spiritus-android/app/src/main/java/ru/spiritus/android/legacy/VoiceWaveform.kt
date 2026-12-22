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
