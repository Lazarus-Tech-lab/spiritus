package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Решение по отпусканию свайпа назад (#213): дальше трети ширины или быстрый жест вправо. */
internal fun shouldCompleteSwipeBack(offsetPx: Float, widthPx: Float, velocityPxPerSec: Float): Boolean =
    widthPx > 0 && (offsetPx > widthPx / 3f || (velocityPxPerSec > 1200f && offsetPx > widthPx * 0.08f))

/**
 * #213: экран можно «смахнуть» вправо, как в Telegram: он едет за пальцем, под ним виден
 * предыдущий экран (рисуется только во время жеста). Жест перехватывается в Initial-проходе
 * только когда движение явно вправо и горизонтальное — свайп влево (ответ) и прокрутка не трогаются.
 */
@Composable
internal fun SwipeBackHost(
    enabled: Boolean,
    current: Dest,
    previous: Dest?,
    onBack: () -> Unit,
    content: @Composable (Dest) -> Unit
) {
    val offset = remember(current) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val slop = with(LocalDensity.current) { 16f * density }
    // Изолированный диспетчер «Назад» для экрана под текущим: его BackHandler'ы не перехватывают
    // системную кнопку, пока он фоновый; станет текущим — переподключатся к настоящему.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val inertBack = remember(lifecycleOwner) {
        object : androidx.activity.OnBackPressedDispatcherOwner {
            override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
            override val lifecycle get() = lifecycleOwner.lifecycle
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        // #238: оба экрана — в одном цикле с key(dest). После pop() Compose переносит уже живой
        // предыдущий экран, а не создаёт его заново (раньше лента перечитывалась и «мигала»,
        // позиция прокрутки терялась). Предыдущий держим в композиции, пока открыт текущий,
        // рисуем только во время свайпа и не пускаем в него касания.
        val layers = listOfNotNull(previous?.takeIf { enabled }, current)
        for (d in layers) {
            key(d) {
                val isCurrent = d == current
                if (isCurrent) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationX = offset.value }
                .then(
                            if (!enabled) Modifier else Modifier.pointerInput(current) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    var total = Offset.Zero
                                    var claimed = false
                                    val tracker = VelocityTracker()
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!change.pressed) break
                                        val delta = change.positionChange()
                                        if (!claimed) {
                                            total += delta
                                            if (total.x > slop && abs(total.x) > abs(total.y) * 1.5f) {
                                                claimed = true
                                            } else if (abs(total.y) > slop || total.x < -slop) {
                                                break // вертикаль или свайп влево — не наш жест
                                            } else continue
                                        }
                                        tracker.addPosition(change.uptimeMillis, change.position)
                                        change.consume()
                                        val next = (offset.value + delta.x).coerceIn(0f, widthPx)
                                        scope.launch { offset.snapTo(next) }
                                    }
                                    if (claimed) {
                                        val velocity = runCatching { tracker.calculateVelocity().x }.getOrDefault(0f)
                                        scope.launch {
                                            if (shouldCompleteSwipeBack(offset.value, widthPx, velocity)) {
                                                offset.animateTo(widthPx, tween(180))
                                                onBack()
                                            } else {
                                                offset.animateTo(0f, tween(200))
                                            }
                                        }
                                    }
                                }
                            }
                        )
                    ) {
                        content(d)
                    }
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawWithContent {
                                if (offset.value > 0f) {
                                    drawContent()
                                    // Затемнение под уезжающим экраном гаснет по мере свайпа.
                                    drawRect(Color.Black.copy(alpha = 0.25f * (1f - (offset.value / widthPx).coerceIn(0f, 1f))))
                                }
                            }
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                    }
                                }
                            }
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides inertBack
                        ) {
                            content(d)
                        }
                    }
                }
            }
        }
    }
}
