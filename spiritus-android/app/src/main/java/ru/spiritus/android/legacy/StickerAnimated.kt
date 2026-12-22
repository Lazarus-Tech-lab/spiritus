package ru.spiritus.android.legacy

import ru.spiritus.android.ui.*
import ru.spiritus.android.ui.theme.*

import android.graphics.drawable.Animatable
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

/**
 * Анимированный стикер (GIF или анимированный WebP) в ленте/просмотрщике: Compose не умеет
 * проигрывать AnimatedImageDrawable, поэтому рисуем его через ImageView (он сам крутит цикл,
 * пока является callback drawable). Пока файл не скачан, не декодируется (ошибка) или
 * API < 28 — показывается [fallback]: статичный кадр или скелетон.
 */
@Composable
internal fun AnimatedSticker(
    path: String,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit
) {
    val drawable = remember(path) { decodeAnimatedSticker(File(path)) }
    if (drawable == null) {
        fallback()
        return
    }
    DisposableEffect(drawable) {
        onDispose { (drawable as? Animatable)?.stop() }
    }
    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        },
        update = { view ->
            if (view.drawable !== drawable) {
                view.setImageDrawable(drawable)
                (drawable as? Animatable)?.start()
            }
        },
        modifier = modifier
    )
}
